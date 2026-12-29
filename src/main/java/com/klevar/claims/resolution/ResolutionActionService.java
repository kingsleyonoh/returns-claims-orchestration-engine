package com.klevar.claims.resolution;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.DisputeWorkbenchService;
import com.klevar.claims.workflow.WorkflowTriggerService;

@Service
public class ResolutionActionService {

    private static final Set<String> TYPES = Set.of("refund", "reship", "reissue_label", "file_carrier_claim",
            "escalate_dispute", "close_no_action");

    private final JdbcTemplate jdbcTemplate;
    private final ClaimQueryService claimQueryService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final WorkflowTriggerService workflowTriggerService;
    private final DisputeWorkbenchService disputeWorkbenchService;

    public ResolutionActionService(JdbcTemplate jdbcTemplate, ClaimQueryService claimQueryService,
            ObjectMapper objectMapper, Clock clock, WorkflowTriggerService workflowTriggerService,
            DisputeWorkbenchService disputeWorkbenchService) {
        this.jdbcTemplate = jdbcTemplate;
        this.claimQueryService = claimQueryService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.workflowTriggerService = workflowTriggerService;
        this.disputeWorkbenchService = disputeWorkbenchService;
    }

    @Transactional
    public QueueResult queue(TenantContext tenantContext, UUID claimId, QueueCommand command) {
        requireTenant(tenantContext);
        ClaimCase claim = claimQueryService.get(tenantContext, claimId);
        String actionType = normalizeType(command.actionType());
        String key = requireText(command.idempotencyKey(), "idempotencyKey");
        String payload = json(command.payload());
        List<UUID> ids = jdbcTemplate.query("""
                insert into resolution_actions (
                    tenant_id, case_id, action_type, status, idempotency_key, payload, result,
                    run_after, created_at, updated_at
                ) values (?, ?, ?, 'queued', ?, ?::jsonb, '{}'::jsonb, ?, ?, ?)
                on conflict (tenant_id, idempotency_key) do nothing
                returning id
                """, (rs, rowNum) -> rs.getObject("id", UUID.class), tenantContext.tenantId(), claimId, actionType,
                key, payload, timestamp(command.runAfter()), now(), now());
        if (ids.isEmpty()) {
            ResolutionAction existing = getByIdempotencyKey(tenantContext, key);
            verifyIdempotentReplay(existing, claimId, actionType);
            return new QueueResult(existing, false);
        }
        ResolutionAction action = get(tenantContext, ids.get(0));
        workflowTriggerService.queueResolutionAction(tenantContext, action);
        disputeWorkbenchService.createDisputedClaimException(tenantContext, claim, action);
        return new QueueResult(action, true);
    }

    static final int DEFAULT_LIST_LIMIT = 500;

    public List<ResolutionAction> listForClaim(TenantContext tenantContext, UUID claimId) {
        requireTenant(tenantContext);
        claimQueryService.get(tenantContext, claimId);
        return jdbcTemplate.query(
                sql() + " where tenant_id = ? and case_id = ? order by created_at asc limit ?",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), claimId, DEFAULT_LIST_LIMIT);
    }

    private ResolutionAction get(TenantContext tenantContext, UUID id) {
        return jdbcTemplate.query(sql() + " where tenant_id = ? and id = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), id).stream().findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Resolution action was not found for tenant"));
    }

    private ResolutionAction getByIdempotencyKey(TenantContext tenantContext, String key) {
        return jdbcTemplate.query(sql() + " where tenant_id = ? and idempotency_key = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), key).stream().findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Resolution action was not found for tenant"));
    }

    private static void verifyIdempotentReplay(ResolutionAction existing, UUID claimId, String actionType) {
        if (!existing.caseId().equals(claimId) || !existing.actionType().equals(actionType)) {
            throw new TenantResourceConflictException(
                    "Idempotency key was already used for a different resolution action");
        }
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }

    private String json(JsonNode node) {
        try {
            return node == null || node.isNull() ? "{}" : objectMapper.writeValueAsString(node);
        } catch (Exception ex) {
            throw new IllegalArgumentException("payload must be valid JSON");
        }
    }

    private static String normalizeType(String value) {
        String normalized = requireText(value, "actionType").toLowerCase(Locale.ROOT);
        if (!TYPES.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported resolution action type");
        }
        return normalized;
    }

    private static ResolutionAction map(ResultSet rs) throws SQLException {
        return new ResolutionAction(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("case_id", UUID.class), rs.getString("action_type"), rs.getString("status"),
                rs.getString("idempotency_key"), rs.getString("payload"), rs.getString("result"),
                instant(rs, "run_after"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static String sql() {
        return """
                select id, tenant_id, case_id, action_type, status, idempotency_key,
                       payload::text, result::text, run_after, created_at, updated_at
                from resolution_actions
                """;
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record QueueCommand(String actionType, String idempotencyKey, JsonNode payload, Instant runAfter) {
    }

    public record QueueResult(ResolutionAction action, boolean created) {
    }
}
