package com.klevar.claims.operations;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.PolicyThresholdSettingsService;
import com.klevar.claims.notification.NotificationOutboxService;
import com.klevar.claims.workflow.WorkflowTriggerService;

@Component
public class StaleCaseEscalatorJob {

    private static final String LOCK_NAME = "stale-case-escalator";
    private static final int BATCH_SIZE = 100;
    private static final int MAX_TENANTS_PER_RUN = 500;

    private final JdbcTemplate jdbcTemplate;
    private final PolicyThresholdSettingsService thresholdSettingsService;
    private final NotificationOutboxService notificationOutboxService;
    private final WorkflowTriggerService workflowTriggerService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public StaleCaseEscalatorJob(JdbcTemplate jdbcTemplate, PolicyThresholdSettingsService thresholdSettingsService,
            NotificationOutboxService notificationOutboxService,
            WorkflowTriggerService workflowTriggerService, DatabaseLockManager lockManager,
            TransactionTemplate transactionTemplate, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.thresholdSettingsService = thresholdSettingsService;
        this.notificationOutboxService = notificationOutboxService;
        this.workflowTriggerService = workflowTriggerService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public int runOnce() {
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            int count = 0;
            for (TenantContext tenant : activeTenants()) {
                count += escalateTenant(tenant);
            }
            return count;
        });
        return processed == null ? 0 : processed;
    }

    private int escalateTenant(TenantContext tenant) {
        int hours = thresholdSettingsService.get(tenant).staleCaseEscalationHours();
        List<ClaimCase> escalated = escalateStaleClaims(tenant, hours);
        if (escalated.isEmpty()) {
            return 0;
        }
        boolean notificationsEnabled = notificationOutboxService.isEnabledForTenant(tenant);
        boolean workflowsEnabled = workflowTriggerService.isEnabledForTenant(tenant);
        for (ClaimCase claim : escalated) {
            if (notificationsEnabled) {
                notificationOutboxService.enqueueClaimLifecycleEventForEnabledTenant(
                        tenant, "claim.evidence_needed", claim);
            }
            if (workflowsEnabled) {
                workflowTriggerService.queueDeadlineEscalationForEnabledTenant(
                        tenant, claim.id(), stalePayload(claim));
            }
        }
        return escalated.size();
    }

    private List<TenantContext> activeTenants() {
        return jdbcTemplate.query("""
                select id, slug, display_name from tenants where is_active = true
                order by created_at asc, id asc
                limit ?
                """, (rs, rowNum) -> TenantContext.api(rs.getObject("id", UUID.class),
                rs.getString("slug"), rs.getString("display_name")), MAX_TENANTS_PER_RUN);
    }

    private List<ClaimCase> escalateStaleClaims(TenantContext tenant, int staleHours) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(staleHours, ChronoUnit.HOURS);
        return jdbcTemplate.query("""
                with stale as (
                    select id from claim_cases
                    where tenant_id = ? and status not in ('approved', 'rejected', 'resolved', 'closed')
                      and priority <> 'urgent' and updated_at <= ?
                    order by updated_at asc, id asc
                    limit ?
                    for update skip locked
                )
                update claim_cases c
                set priority = 'urgent', updated_at = ?
                from stale
                where c.tenant_id = ? and c.id = stale.id and c.priority <> 'urgent'
                returning c.id, c.tenant_id, c.shipment_id, c.claim_number, c.case_type, c.status, c.priority,
                          c.owner_user_id, c.carrier_deadline_at, c.customer_deadline_at, c.estimated_amount,
                          c.refund_amount, c.reimbursement_amount, c.currency, c.summary, c.classification::text,
                          c.resolution_summary, c.created_at, c.updated_at
                """, (rs, rowNum) -> CaseDeadlineScannerJob.mapClaim(rs),
                tenant.tenantId(), Timestamp.from(cutoff), BATCH_SIZE, Timestamp.from(now), tenant.tenantId());
    }

    private ObjectNode stalePayload(ClaimCase claim) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("reason", "stale_case");
        node.put("claimId", claim.id().toString());
        node.put("claimNumber", claim.claimNumber());
        node.put("status", claim.status());
        return node;
    }
}
