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
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.PolicyThresholdSettingsService;
import com.klevar.claims.notification.NotificationOutboxService;
import com.klevar.claims.workflow.WorkflowTriggerService;

@Component
public class StaleCaseEscalatorJob {

    private static final String LOCK_NAME = "stale-case-escalator";
    private static final int BATCH_SIZE = 100;

    private final JdbcTemplate jdbcTemplate;
    private final PolicyThresholdSettingsService thresholdSettingsService;
    private final ClaimQueryService claimQueryService;
    private final NotificationOutboxService notificationOutboxService;
    private final WorkflowTriggerService workflowTriggerService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public StaleCaseEscalatorJob(JdbcTemplate jdbcTemplate, PolicyThresholdSettingsService thresholdSettingsService,
            ClaimQueryService claimQueryService, NotificationOutboxService notificationOutboxService,
            WorkflowTriggerService workflowTriggerService, DatabaseLockManager lockManager,
            TransactionTemplate transactionTemplate, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.thresholdSettingsService = thresholdSettingsService;
        this.claimQueryService = claimQueryService;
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
        int count = 0;
        for (UUID claimId : staleClaimIds(tenant, hours)) {
            int updated = markUrgent(tenant, claimId);
            if (updated == 1) {
                ClaimCase claim = claimQueryService.get(tenant, claimId);
                notificationOutboxService.enqueueClaimLifecycleEvent(tenant, "claim.evidence_needed", claim);
                workflowTriggerService.queueDeadlineEscalation(tenant, claim.id(), stalePayload(claim));
                count++;
            }
        }
        return count;
    }

    private List<TenantContext> activeTenants() {
        return jdbcTemplate.query("""
                select id, slug, display_name from tenants where is_active = true order by created_at asc, id asc
                """, (rs, rowNum) -> TenantContext.api(rs.getObject("id", UUID.class),
                rs.getString("slug"), rs.getString("display_name")));
    }

    private List<UUID> staleClaimIds(TenantContext tenant, int staleHours) {
        Instant cutoff = Instant.now(clock).minus(staleHours, ChronoUnit.HOURS);
        return jdbcTemplate.queryForList("""
                select id from claim_cases
                where tenant_id = ? and status not in ('approved', 'rejected', 'resolved', 'closed')
                  and priority <> 'urgent' and updated_at <= ?
                order by updated_at asc, id asc
                limit ?
                """, UUID.class, tenant.tenantId(), Timestamp.from(cutoff), BATCH_SIZE);
    }

    private int markUrgent(TenantContext tenant, UUID claimId) {
        return jdbcTemplate.update("""
                update claim_cases set priority='urgent', updated_at=?
                where tenant_id=? and id=? and priority <> 'urgent'
                """, Timestamp.from(Instant.now(clock)), tenant.tenantId(), claimId);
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
