package com.klevar.claims.claim;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ClaimQueryService {

    private static final Set<String> STATUSES = Set.of("intake", "waiting_evidence", "in_review", "submitted",
            "approved", "rejected", "resolved", "closed");
    private static final Set<String> PRIORITIES = Set.of("low", "medium", "high", "urgent");
    private static final Set<String> CASE_TYPES = Set.of("failed_attempt", "return_request", "delivery_exception",
            "incorrect_address", "customer_refund", "carrier_reimbursement", "lost_parcel", "damage_claim");
    private static final Set<String> CARRIERS = Set.of("dhl", "dpd", "gls", "manual");
    private static final Set<String> DEADLINES = Set.of("overdue", "due_24h", "due_7d", "no_deadline",
            "carrier", "customer");
    private static final int FIRST_PAINT_QUEUE_LIMIT = 100;
    static final int DEFAULT_LIST_LIMIT = 500;

    private final JdbcTemplate jdbcTemplate;
    private final ClaimQueueSqlBuilder queueSqlBuilder;

    public ClaimQueryService(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.queueSqlBuilder = new ClaimQueueSqlBuilder(clock);
    }

    public List<ClaimCase> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query(
                baseClaimSql() + " where tenant_id = ? order by updated_at desc, created_at desc limit ?",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), DEFAULT_LIST_LIMIT);
    }

    public ClaimCase get(TenantContext tenantContext, UUID id) {
        requireTenant(tenantContext);
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        return jdbcTemplate.query(baseClaimSql() + " where tenant_id = ? and id = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Claim was not found for tenant"));
    }

    public List<ClaimQueueRow> queue(TenantContext tenantContext, ClaimQueueFilter filter) {
        requireTenant(tenantContext);
        ClaimQueueSqlBuilder.SqlParts parts = queueSql(tenantContext.tenantId(),
                filter == null ? ClaimQueueFilter.empty() : filter);
        return jdbcTemplate.query(parts.sql(), (rs, rowNum) -> mapQueueRow(rs), parts.params().toArray());
    }

    public ClaimQueuePage queueFirstPage(TenantContext tenantContext, ClaimQueueFilter filter) {
        requireTenant(tenantContext);
        ClaimQueueSqlBuilder.SqlParts parts = queueSql(tenantContext.tenantId(),
                filter == null ? ClaimQueueFilter.empty() : filter, FIRST_PAINT_QUEUE_LIMIT);
        List<ClaimQueueRowWithTotal> rows = jdbcTemplate.query(parts.sql(), (rs, rowNum) ->
                new ClaimQueueRowWithTotal(mapQueueRow(rs), rs.getInt("total_count")), parts.params().toArray());
        int total = rows.isEmpty() ? 0 : rows.getFirst().totalCount();
        return new ClaimQueuePage(rows.stream().map(ClaimQueueRowWithTotal::row).toList(), total,
                FIRST_PAINT_QUEUE_LIMIT);
    }

    public List<ClaimQueueRow> linkedToShipment(TenantContext tenantContext, UUID shipmentId) {
        if (shipmentId == null) {
            throw new IllegalArgumentException("shipmentId is required");
        }
        return queue(tenantContext, ClaimQueueFilter.empty().withShipmentId(shipmentId));
    }

    private ClaimQueueSqlBuilder.SqlParts queueSql(UUID tenantId, ClaimQueueFilter filter) {
        return queueSql(tenantId, filter, DEFAULT_LIST_LIMIT);
    }

    private ClaimQueueSqlBuilder.SqlParts queueSql(UUID tenantId, ClaimQueueFilter filter, Integer limit) {
        return queueSqlBuilder.build(tenantId, filter.validated(), limit);
    }

    private static String baseClaimSql() {
        return """
                select id, tenant_id, shipment_id, claim_number, case_type, status, priority,
                       owner_user_id, carrier_deadline_at, customer_deadline_at, estimated_amount,
                       refund_amount, reimbursement_amount, currency, summary, classification::text,
                       resolution_summary, created_at, updated_at
                from claim_cases
                """;
    }

    private static ClaimCase map(ResultSet rs) throws SQLException {
        return new ClaimCase(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("shipment_id", UUID.class), rs.getString("claim_number"), rs.getString("case_type"),
                rs.getString("status"), rs.getString("priority"), rs.getObject("owner_user_id", UUID.class),
                instant(rs, "carrier_deadline_at"), instant(rs, "customer_deadline_at"),
                rs.getBigDecimal("estimated_amount"), rs.getBigDecimal("refund_amount"),
                rs.getBigDecimal("reimbursement_amount"), rs.getString("currency"), rs.getString("summary"),
                rs.getString("classification"), rs.getString("resolution_summary"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record ClaimQueueFilter(String status, UUID ownerUserId, String priority, String carrier, String deadline,
            String caseType, UUID shipmentId) {
        public static ClaimQueueFilter empty() {
            return new ClaimQueueFilter(null, null, null, null, null, null, null);
        }

        ClaimQueueFilter withShipmentId(UUID id) {
            return new ClaimQueueFilter(status, ownerUserId, priority, carrier, deadline, caseType, id);
        }

        ClaimQueueFilter validated() {
            validate(status, STATUSES, "status");
            validate(priority, PRIORITIES, "priority");
            validate(carrier, CARRIERS, "carrier");
            validate(deadline, DEADLINES, "deadline");
            validate(caseType, CASE_TYPES, "caseType");
            return this;
        }

    }

    public record ClaimQueuePage(List<ClaimQueueRow> rows, int totalCount, int firstPaintLimit) {
        public boolean limited() {
            return totalCount > rows.size();
        }
    }

    public record ClaimQueueRow(UUID id, UUID shipmentId, String claimNumber, String caseType, String status,
            String priority, UUID ownerUserId, String ownerName, String carrier, String trackingNumber,
            Instant carrierDeadlineAt, Instant customerDeadlineAt, String summary, Instant updatedAt) {
    }

    private record ClaimQueueRowWithTotal(ClaimQueueRow row, int totalCount) {
    }

    private static ClaimQueueRow mapQueueRow(ResultSet rs) throws SQLException {
        return new ClaimQueueRow(rs.getObject("id", UUID.class), rs.getObject("shipment_id", UUID.class),
                rs.getString("claim_number"), rs.getString("case_type"), rs.getString("status"),
                rs.getString("priority"), rs.getObject("owner_user_id", UUID.class), rs.getString("owner_name"),
                rs.getString("carrier"), rs.getString("tracking_number"), instant(rs, "carrier_deadline_at"),
                instant(rs, "customer_deadline_at"), rs.getString("summary"),
                rs.getTimestamp("updated_at").toInstant());
    }

    private static void validate(String value, Set<String> allowed, String field) {
        if (value != null && !value.isBlank() && !allowed.contains(value)) {
            throw new IllegalArgumentException("Unsupported filter value for " + field);
        }
    }
}
