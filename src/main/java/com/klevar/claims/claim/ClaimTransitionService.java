package com.klevar.claims.claim;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.DisputeWorkbenchService;
import com.klevar.claims.notification.NotificationOutboxService;

@Service
public class ClaimTransitionService {

    private static final Set<String> STATUSES = Set.of("intake", "waiting_evidence", "in_review", "submitted",
            "approved", "rejected", "resolved", "closed");
    private static final Map<String, Set<String>> ALLOWED = Map.of(
            "intake", Set.of("waiting_evidence", "in_review", "closed"),
            "waiting_evidence", Set.of("in_review", "closed"),
            "in_review", Set.of("submitted", "rejected", "resolved", "closed"),
            "submitted", Set.of("approved", "rejected"),
            "approved", Set.of("resolved", "closed"),
            "rejected", Set.of("in_review", "closed"),
            "resolved", Set.of("closed"),
            "closed", Set.of());

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;
    private final AuditWriter auditWriter;
    private final ClaimQueryService queryService;
    private final NotificationOutboxService notificationOutboxService;
    private final DisputeWorkbenchService disputeWorkbenchService;

    public ClaimTransitionService(JdbcTemplate jdbcTemplate, Clock clock, AuditWriter auditWriter,
            ClaimQueryService queryService, NotificationOutboxService notificationOutboxService,
            DisputeWorkbenchService disputeWorkbenchService) {
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
        this.auditWriter = auditWriter;
        this.queryService = queryService;
        this.notificationOutboxService = notificationOutboxService;
        this.disputeWorkbenchService = disputeWorkbenchService;
    }

    @Transactional(noRollbackFor = InvalidClaimTransitionException.class)
    public ClaimCase transition(TenantContext tenantContext, UUID claimId, TransitionCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("command is required");
        }
        ClaimCase before = queryService.get(tenantContext, claimId);
        String targetStatus = normalizeStatus(command.status());
        if (before.status().equals(targetStatus)) {
            return before;
        }
        assertAllowed(tenantContext, before, targetStatus);
        jdbcTemplate.update("""
                update claim_cases
                set status = ?, resolution_summary = coalesce(?, resolution_summary), updated_at = ?
                where tenant_id = ? and id = ?
                """, targetStatus, nullableText(command.resolutionSummary()), Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId(), claimId);
        ClaimCase after = queryService.get(tenantContext, claimId);
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "claim_case", after.id(), "claim.transitioned", ClaimAuditState.from(before),
                ClaimAuditState.from(after), clock));
        enqueueLifecycleNotification(tenantContext, after);
        createDisputeExceptionIfNeeded(tenantContext, after);
        return after;
    }

    private void createDisputeExceptionIfNeeded(TenantContext tenantContext, ClaimCase after) {
        if ("rejected".equals(after.status())) {
            disputeWorkbenchService.createRejectedClaimException(tenantContext, after);
        }
    }

    private void enqueueLifecycleNotification(TenantContext tenantContext, ClaimCase after) {
        if ("resolved".equals(after.status()) || "rejected".equals(after.status())) {
            notificationOutboxService.enqueueClaimLifecycleEvent(tenantContext, "claim." + after.status(), after);
        }
    }

    private void assertAllowed(TenantContext tenantContext, ClaimCase before, String targetStatus) {
        if (before.status().equals(targetStatus)) {
            return;
        }
        if (!ALLOWED.getOrDefault(before.status(), Set.of()).contains(targetStatus)) {
            String reason = "claim status cannot transition from " + before.status() + " to " + targetStatus;
            auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                    "claim_case", before.id(), "claim.transition.rejected", ClaimAuditState.from(before),
                    rejectedAuditState(before.status(), targetStatus, reason), clock));
            throw new InvalidClaimTransitionException(reason);
        }
    }

    private static Map<String, Object> rejectedAuditState(String currentStatus, String attemptedStatus, String reason) {
        return Map.of(
                "currentStatus", currentStatus,
                "attemptedStatus", attemptedStatus,
                "rejectionReason", reason);
    }

    private static String normalizeStatus(String value) {
        String normalized = ClaimFieldNormalizer.requiredText(value, "status").toLowerCase(java.util.Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("status is not supported");
        }
        return normalized;
    }

    private static String nullableText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record TransitionCommand(String status, String resolutionSummary) {
    }

    static final class InvalidClaimTransitionException extends IllegalArgumentException {

        InvalidClaimTransitionException(String message) {
            super(message);
        }
    }
}
