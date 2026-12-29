package com.klevar.claims.operations;

import java.sql.ResultSet;
import java.sql.SQLException;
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
import com.klevar.claims.observability.ObservabilityMetrics;
import com.klevar.claims.workflow.WorkflowTriggerService;

@Component
public class CaseDeadlineScannerJob {

    private static final String LOCK_NAME = "case-deadline-scanner";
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
    private final ObservabilityMetrics metrics;

    public CaseDeadlineScannerJob(JdbcTemplate jdbcTemplate, PolicyThresholdSettingsService thresholdSettingsService,
            NotificationOutboxService notificationOutboxService, WorkflowTriggerService workflowTriggerService,
            DatabaseLockManager lockManager, TransactionTemplate transactionTemplate, ObjectMapper objectMapper,
            Clock clock, ObservabilityMetrics metrics) {
        this.jdbcTemplate = jdbcTemplate;
        this.thresholdSettingsService = thresholdSettingsService;
        this.notificationOutboxService = notificationOutboxService;
        this.workflowTriggerService = workflowTriggerService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.metrics = metrics;
    }

    public int runOnce() {
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            int count = 0;
            for (TenantContext tenant : activeTenants()) {
                count += scanTenant(tenant);
            }
            return count;
        });
        return processed == null ? 0 : processed;
    }

    private int scanTenant(TenantContext tenant) {
        int hours = thresholdSettingsService.get(tenant).carrierDeadlineWarningHours();
        List<ClaimCase> due = dueClaims(tenant, hours);
        if (due.isEmpty()) {
            return 0;
        }
        boolean notificationsEnabled = notificationOutboxService.isEnabledForTenant(tenant);
        boolean workflowsEnabled = workflowTriggerService.isEnabledForTenant(tenant);
        if (!notificationsEnabled && !workflowsEnabled) {
            return 0;
        }
        int count = 0;
        for (ClaimCase claim : due) {
            boolean notified = notificationsEnabled
                    && notificationOutboxService.enqueueClaimLifecycleEventForEnabledTenant(
                            tenant, "claim.deadline_approaching", claim);
            boolean triggered = workflowsEnabled
                    && workflowTriggerService.queueDeadlineEscalationForEnabledTenant(
                            tenant, claim.id(), deadlinePayload(claim));
            if (notified || triggered) {
                metrics.recordDeadlineBreach(deadlineReason(claim));
                count++;
            }
        }
        return count;
    }

    private List<TenantContext> activeTenants() {
        return jdbcTemplate.query("""
                select id, slug, display_name from tenants where is_active = true
                order by created_at asc, id asc
                limit ?
                """, (rs, rowNum) -> TenantContext.api(rs.getObject("id", UUID.class),
                rs.getString("slug"), rs.getString("display_name")), MAX_TENANTS_PER_RUN);
    }

    private List<ClaimCase> dueClaims(TenantContext tenant, int warningHours) {
        Instant cutoff = Instant.now(clock).plus(warningHours, ChronoUnit.HOURS);
        return jdbcTemplate.query("""
                select id, tenant_id, shipment_id, claim_number, case_type, status, priority,
                       owner_user_id, carrier_deadline_at, customer_deadline_at, estimated_amount,
                       refund_amount, reimbursement_amount, currency, summary, classification::text,
                       resolution_summary, created_at, updated_at
                from claim_cases
                where tenant_id = ? and status not in ('approved', 'rejected', 'resolved', 'closed')
                  and least(coalesce(carrier_deadline_at, 'infinity'::timestamptz),
                            coalesce(customer_deadline_at, 'infinity'::timestamptz)) <= ?
                  and not exists (
                      select 1 from workflow_triggers w
                      where w.tenant_id=claim_cases.tenant_id and w.case_id=claim_cases.id
                        and w.trigger_type='deadline_escalation'
                        and w.status in ('pending', 'triggered')
                  )
                order by carrier_deadline_at asc nulls last, customer_deadline_at asc nulls last, id asc
                limit ?
                """, (rs, rowNum) -> mapClaim(rs), tenant.tenantId(), Timestamp.from(cutoff), BATCH_SIZE);
    }

    private ObjectNode deadlinePayload(ClaimCase claim) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("reason", deadlineReason(claim));
        node.put("claimId", claim.id().toString());
        node.put("claimNumber", claim.claimNumber());
        return node;
    }

    private String deadlineReason(ClaimCase claim) {
        Instant carrier = claim.carrierDeadlineAt();
        Instant customer = claim.customerDeadlineAt();
        if (carrier != null && (customer == null || !customer.isBefore(carrier))) {
            return "carrier_deadline";
        }
        return "customer_deadline";
    }

    static ClaimCase mapClaim(ResultSet rs) throws SQLException {
        return new ClaimCase(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("shipment_id", UUID.class), rs.getString("claim_number"), rs.getString("case_type"),
                rs.getString("status"), rs.getString("priority"), rs.getObject("owner_user_id", UUID.class),
                instant(rs, "carrier_deadline_at"), instant(rs, "customer_deadline_at"),
                rs.getBigDecimal("estimated_amount"), rs.getBigDecimal("refund_amount"),
                rs.getBigDecimal("reimbursement_amount"), rs.getString("currency"), rs.getString("summary"),
                rs.getString("classification"), rs.getString("resolution_summary"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }
}
