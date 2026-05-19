package com.klevar.claims.claim;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ClaimQueryService {

    private final JdbcTemplate jdbcTemplate;

    public ClaimQueryService(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ClaimCase> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select id, tenant_id, shipment_id, claim_number, case_type, status, priority,
                       owner_user_id, carrier_deadline_at, customer_deadline_at, estimated_amount,
                       refund_amount, reimbursement_amount, currency, summary, classification::text,
                       resolution_summary, created_at, updated_at
                from claim_cases
                where tenant_id = ?
                order by updated_at desc, created_at desc
                """, (rs, rowNum) -> map(rs), tenantContext.tenantId());
    }

    public ClaimCase get(TenantContext tenantContext, UUID id) {
        requireTenant(tenantContext);
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        return jdbcTemplate.query("""
                select id, tenant_id, shipment_id, claim_number, case_type, status, priority,
                       owner_user_id, carrier_deadline_at, customer_deadline_at, estimated_amount,
                       refund_amount, reimbursement_amount, currency, summary, classification::text,
                       resolution_summary, created_at, updated_at
                from claim_cases
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> map(rs), tenantContext.tenantId(), id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Claim was not found for tenant"));
    }

    private static ClaimCase map(ResultSet rs) throws SQLException {
        return new ClaimCase(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("shipment_id", UUID.class),
                rs.getString("claim_number"),
                rs.getString("case_type"),
                rs.getString("status"),
                rs.getString("priority"),
                rs.getObject("owner_user_id", UUID.class),
                instant(rs, "carrier_deadline_at"),
                instant(rs, "customer_deadline_at"),
                rs.getBigDecimal("estimated_amount"),
                rs.getBigDecimal("refund_amount"),
                rs.getBigDecimal("reimbursement_amount"),
                rs.getString("currency"),
                rs.getString("summary"),
                rs.getString("classification"),
                rs.getString("resolution_summary"),
                instant(rs, "created_at"),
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
}
