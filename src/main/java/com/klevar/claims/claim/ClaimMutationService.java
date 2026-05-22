package com.klevar.claims.claim;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ClaimMutationService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AuditWriter auditWriter;
    private final ClaimQueryService queryService;

    public ClaimMutationService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock,
            AuditWriter auditWriter, ClaimQueryService queryService) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.auditWriter = auditWriter;
        this.queryService = queryService;
    }

    @Transactional
    public ClaimCase patch(TenantContext tenantContext, UUID claimId, PatchClaimCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("command is required");
        }
        ClaimCase before = queryService.get(tenantContext, claimId);
        ClaimPatchValues values = ClaimPatchValues.from(command, before, objectMapper);
        jdbcTemplate.update("""
                update claim_cases
                set priority = ?, carrier_deadline_at = ?, customer_deadline_at = ?, estimated_amount = ?,
                    refund_amount = ?, reimbursement_amount = ?, currency = ?, summary = ?,
                    classification = ?::jsonb, updated_at = ?
                where tenant_id = ? and id = ?
                """, values.priority(), timestamp(values.carrierDeadlineAt()), timestamp(values.customerDeadlineAt()),
                values.estimatedAmount(), values.refundAmount(), values.reimbursementAmount(), values.currency(),
                values.summary(), values.classification(), Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId(), claimId);
        ClaimCase after = queryService.get(tenantContext, claimId);
        audit(tenantContext, after.id(), "claim.updated", before, after);
        return after;
    }

    @Transactional
    public ClaimCase assign(TenantContext tenantContext, UUID claimId, AssignClaimCommand command) {
        if (command == null || command.ownerUserId() == null) {
            throw new IllegalArgumentException("ownerUserId is required");
        }
        ClaimCase before = queryService.get(tenantContext, claimId);
        assertTenantOwner(tenantContext, command.ownerUserId());
        jdbcTemplate.update("""
                update claim_cases
                set owner_user_id = ?, updated_at = ?
                where tenant_id = ? and id = ?
                """, command.ownerUserId(), Timestamp.from(Instant.now(clock)), tenantContext.tenantId(), claimId);
        ClaimCase after = queryService.get(tenantContext, claimId);
        audit(tenantContext, after.id(), "claim.assigned", before, after);
        return after;
    }

    private void assertTenantOwner(TenantContext tenantContext, UUID ownerUserId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from tenant_users where tenant_id = ? and id = ? and is_active = true",
                Integer.class, tenantContext.tenantId(), ownerUserId);
        if (count == null || count == 0) {
            throw new TenantResourceNotFoundException("Owner user was not found for tenant");
        }
    }

    private void audit(TenantContext tenantContext, UUID claimId, String action, ClaimCase before, ClaimCase after) {
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "claim_case", claimId, action, ClaimAuditState.from(before), ClaimAuditState.from(after), clock));
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    public record PatchClaimCommand(String priority, Instant carrierDeadlineAt, Instant customerDeadlineAt,
            BigDecimal estimatedAmount, BigDecimal refundAmount, BigDecimal reimbursementAmount, String currency,
            String summary, String classification) {
    }

    public record AssignClaimCommand(UUID ownerUserId) {
    }

    private record ClaimPatchValues(String priority, Instant carrierDeadlineAt, Instant customerDeadlineAt,
            BigDecimal estimatedAmount, BigDecimal refundAmount, BigDecimal reimbursementAmount, String currency,
            String summary, String classification) {

        static ClaimPatchValues from(PatchClaimCommand command, ClaimCase before, ObjectMapper objectMapper) {
            return new ClaimPatchValues(
                    command.priority() == null ? before.priority() : ClaimFieldNormalizer.priority(command.priority()),
                    command.carrierDeadlineAt() == null ? before.carrierDeadlineAt() : command.carrierDeadlineAt(),
                    command.customerDeadlineAt() == null ? before.customerDeadlineAt() : command.customerDeadlineAt(),
                    command.estimatedAmount() == null ? before.estimatedAmount()
                            : ClaimFieldNormalizer.amount(command.estimatedAmount(), "estimatedAmount"),
                    command.refundAmount() == null ? before.refundAmount()
                            : ClaimFieldNormalizer.amount(command.refundAmount(), "refundAmount"),
                    command.reimbursementAmount() == null ? before.reimbursementAmount()
                            : ClaimFieldNormalizer.amount(command.reimbursementAmount(), "reimbursementAmount"),
                    command.currency() == null ? before.currency()
                            : ClaimFieldNormalizer.currency(command.currency(), before.currency()),
                    command.summary() == null ? before.summary()
                            : ClaimFieldNormalizer.requiredText(command.summary(), "summary"),
                    command.classification() == null ? before.classification()
                            : ClaimFieldNormalizer.json(command.classification(), objectMapper, "classification"));
        }
    }
}
