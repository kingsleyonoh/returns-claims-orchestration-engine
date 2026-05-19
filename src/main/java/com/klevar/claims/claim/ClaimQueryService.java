package com.klevar.claims.claim;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public ClaimQueryService(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public List<ClaimCase> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query(baseClaimSql() + " where tenant_id = ? order by updated_at desc, created_at desc",
                (rs, rowNum) -> map(rs), tenantContext.tenantId());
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
        SqlParts parts = queueSql(tenantContext.tenantId(), filter == null ? ClaimQueueFilter.empty() : filter);
        return jdbcTemplate.query(parts.sql(), (rs, rowNum) -> new ClaimQueueRow(
                rs.getObject("id", UUID.class), rs.getObject("shipment_id", UUID.class),
                rs.getString("claim_number"), rs.getString("case_type"), rs.getString("status"),
                rs.getString("priority"), rs.getObject("owner_user_id", UUID.class), rs.getString("owner_name"),
                rs.getString("carrier"), rs.getString("tracking_number"), instant(rs, "carrier_deadline_at"),
                instant(rs, "customer_deadline_at"), rs.getString("summary"),
                rs.getTimestamp("updated_at").toInstant()), parts.params().toArray());
    }

    public List<ClaimQueueRow> linkedToShipment(TenantContext tenantContext, UUID shipmentId) {
        if (shipmentId == null) {
            throw new IllegalArgumentException("shipmentId is required");
        }
        return queue(tenantContext, ClaimQueueFilter.empty().withShipmentId(shipmentId));
    }

    private SqlParts queueSql(UUID tenantId, ClaimQueueFilter filter) {
        List<Object> params = new ArrayList<>(List.of(tenantId));
        StringBuilder sql = new StringBuilder("""
                select c.id, c.shipment_id, c.claim_number, c.case_type, c.status, c.priority,
                       c.owner_user_id, u.display_name as owner_name, s.carrier, s.tracking_number,
                       c.carrier_deadline_at, c.customer_deadline_at, c.summary, c.updated_at
                from claim_cases c
                left join tenant_users u on u.tenant_id = c.tenant_id and u.id = c.owner_user_id
                left join shipments s on s.tenant_id = c.tenant_id and s.id = c.shipment_id
                where c.tenant_id = ?
                """);
        filter.validated().appendTo(sql, params, clock);
        sql.append(" order by coalesce(c.carrier_deadline_at, c.customer_deadline_at, c.updated_at) asc, c.updated_at desc");
        return new SqlParts(sql.toString(), params);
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

        void appendTo(StringBuilder sql, List<Object> params, Clock clock) {
            append(sql, params, "c.status", status);
            append(sql, params, "c.owner_user_id", ownerUserId);
            append(sql, params, "c.priority", priority);
            append(sql, params, "s.carrier", carrier);
            append(sql, params, "c.case_type", caseType);
            append(sql, params, "c.shipment_id", shipmentId);
            appendDeadline(sql, params, deadline, clock);
        }
    }

    public record ClaimQueueRow(UUID id, UUID shipmentId, String claimNumber, String caseType, String status,
            String priority, UUID ownerUserId, String ownerName, String carrier, String trackingNumber,
            Instant carrierDeadlineAt, Instant customerDeadlineAt, String summary, Instant updatedAt) {
    }

    private record SqlParts(String sql, List<Object> params) {
    }

    private static void append(StringBuilder sql, List<Object> params, String column, Object value) {
        if (value != null && !(value instanceof String text && text.isBlank())) {
            sql.append(" and ").append(column).append(" = ?\n");
            params.add(value);
        }
    }

    private static void appendDeadline(StringBuilder sql, List<Object> params, String deadline, Clock clock) {
        if (deadline == null || deadline.isBlank()) {
            return;
        }
        if ("carrier".equals(deadline) || "customer".equals(deadline) || "no_deadline".equals(deadline)) {
            appendDeadlinePresence(sql, deadline);
            return;
        }
        sql.append(" and least(coalesce(c.carrier_deadline_at, 'infinity'::timestamptz), ")
                .append("coalesce(c.customer_deadline_at, 'infinity'::timestamptz)) <= ?\n");
        long days = "due_24h".equals(deadline) ? 1 : 7;
        params.add(Timestamp.from("overdue".equals(deadline) ? Instant.now(clock)
                : Instant.now(clock).plus(days, ChronoUnit.DAYS)));
    }

    private static void appendDeadlinePresence(StringBuilder sql, String deadline) {
        if ("carrier".equals(deadline)) {
            sql.append(" and c.carrier_deadline_at is not null\n");
        } else if ("customer".equals(deadline)) {
            sql.append(" and c.customer_deadline_at is not null\n");
        } else {
            sql.append(" and c.carrier_deadline_at is null and c.customer_deadline_at is null\n");
        }
    }

    private static void validate(String value, Set<String> allowed, String field) {
        if (value != null && !value.isBlank() && !allowed.contains(value)) {
            throw new IllegalArgumentException("Unsupported filter value for " + field);
        }
    }
}
