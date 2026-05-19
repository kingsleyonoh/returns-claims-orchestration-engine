package com.klevar.claims.claim;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ClaimAutoCaseService {

    private static final Map<String, AutoCaseDefaults> DEFAULTS = Map.of(
            "failed_attempt", new AutoCaseDefaults("failed_attempt", "medium"),
            "returned", new AutoCaseDefaults("return_request", "high"),
            "exception", new AutoCaseDefaults("delivery_exception", "high"));

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AuditWriter auditWriter;
    private final ClaimCreateService claimCreateService;
    private final ClaimQueryService claimQueryService;

    public ClaimAutoCaseService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock,
            AuditWriter auditWriter, ClaimCreateService claimCreateService, ClaimQueryService claimQueryService) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.auditWriter = auditWriter;
        this.claimCreateService = claimCreateService;
        this.claimQueryService = claimQueryService;
    }

    public Optional<ClaimCase> createOrUpdateForEvent(TenantContext tenantContext, AutoCaseCommand command) {
        AutoCaseDefaults defaults = DEFAULTS.get(command.status());
        if (defaults == null) {
            return Optional.empty();
        }
        Optional<ClaimCase> existing = existingCase(tenantContext, command.shipmentId(), defaults.caseType());
        if (existing.isPresent()) {
            return Optional.of(touchExistingCase(tenantContext, existing.get(), command));
        }
        ClaimCase created = claimCreateService.create(tenantContext, new ClaimCreateService.CreateClaimCommand(
                command.shipmentId(), defaults.caseType(), defaults.priority(), null, null, null, null, null, null,
                null, summary(command), classification(command)));
        return Optional.of(created);
    }

    private Optional<ClaimCase> existingCase(TenantContext tenantContext, UUID shipmentId, String caseType) {
        return jdbcTemplate.query("""
                select id from claim_cases
                where tenant_id = ? and shipment_id = ? and case_type = ? and status <> 'closed'
                order by created_at asc
                limit 1
                """, (rs, rowNum) -> rs.getObject("id", UUID.class), tenantContext.tenantId(), shipmentId, caseType)
                .stream()
                .findFirst()
                .map(id -> claimQueryService.get(tenantContext, id));
    }

    private ClaimCase touchExistingCase(TenantContext tenantContext, ClaimCase before, AutoCaseCommand command) {
        jdbcTemplate.update("""
                update claim_cases
                set classification = classification || ?::jsonb, updated_at = ?
                where tenant_id = ? and id = ?
                """, classification(command), Timestamp.from(Instant.now(clock)), tenantContext.tenantId(), before.id());
        ClaimCase after = claimQueryService.get(tenantContext, before.id());
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "claim_case", after.id(), "claim.auto_case_updated", ClaimAuditState.from(before),
                ClaimAuditState.from(after), clock));
        return after;
    }

    private String summary(AutoCaseCommand command) {
        return "Auto-created from " + command.status() + " shipment event for " + command.trackingNumber();
    }

    private String classification(AutoCaseCommand command) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "source", "shipment_event",
                    "status", command.status(),
                    "eventId", command.eventId().toString(),
                    "sourceEventId", command.sourceEventId() == null ? "" : command.sourceEventId()));
        } catch (Exception ex) {
            throw new IllegalArgumentException("auto-case classification must be JSON serializable", ex);
        }
    }

    public record AutoCaseCommand(UUID shipmentId, String trackingNumber, String status, UUID eventId,
            String sourceEventId) {
    }

    private record AutoCaseDefaults(String caseType, String priority) {
    }
}
