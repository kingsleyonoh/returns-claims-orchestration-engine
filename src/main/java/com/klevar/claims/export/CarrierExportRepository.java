package com.klevar.claims.export;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Repository
class CarrierExportRepository {

    static final int DEFAULT_LIST_LIMIT = 500;

    private final JdbcTemplate jdbcTemplate;

    CarrierExportRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    List<CarrierExport> listForClaim(TenantContext tenantContext, UUID claimId) {
        return jdbcTemplate.query(
                sql() + " where tenant_id = ? and case_id = ? order by created_at asc limit ?",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), claimId, DEFAULT_LIST_LIMIT);
    }

    List<CarrierExport> listForTenant(TenantContext tenantContext) {
        return jdbcTemplate.query(
                sql() + " where tenant_id = ? order by created_at desc limit ?",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), DEFAULT_LIST_LIMIT);
    }

    CarrierExport get(TenantContext tenantContext, UUID exportId) {
        return jdbcTemplate.query(sql() + " where tenant_id = ? and id = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), exportId).stream().findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Carrier export was not found for tenant"));
    }

    UUID insertQueued(TenantContext tenantContext, UUID claimId, String carrier, String format,
            String snapshot, Instant now) {
        return jdbcTemplate.queryForObject("""
                insert into carrier_exports (
                    tenant_id, case_id, carrier, format, status, payload_snapshot, created_at, updated_at
                ) values (?, ?, ?, ?, 'queued', ?::jsonb, ?, ?) returning id
                """, UUID.class, tenantContext.tenantId(), claimId, carrier, format, snapshot,
                Timestamp.from(now), Timestamp.from(now));
    }

    int markGenerated(TenantContext tenantContext, UUID exportId, String path, Instant now) {
        return jdbcTemplate.update("""
                update carrier_exports
                set status='generated', file_path=?, failure_reason=null, updated_at=?
                where tenant_id=? and id=? and status='queued'
                """, path, Timestamp.from(now), tenantContext.tenantId(), exportId);
    }

    int markPacketBuilt(TenantContext tenantContext, UUID exportId, String snapshot, Instant now) {
        return jdbcTemplate.update("""
                update carrier_exports
                set payload_snapshot=?::jsonb, updated_at=?
                where tenant_id=? and id=? and status='queued' and payload_snapshot = '{}'::jsonb
                """, snapshot, Timestamp.from(now), tenantContext.tenantId(), exportId);
    }

    List<QueuedCarrierExport> queuedWithoutSnapshot(int limit) {
        return queued("and e.payload_snapshot = '{}'::jsonb", limit);
    }

    List<QueuedCarrierExport> queuedWithSnapshot(int limit) {
        return queued("and e.payload_snapshot <> '{}'::jsonb", limit);
    }

    private List<QueuedCarrierExport> queued(String snapshotPredicate, int limit) {
        return jdbcTemplate.query("""
                select e.id, e.tenant_id, t.slug, t.display_name, e.case_id, e.format, e.payload_snapshot::text
                from carrier_exports e
                join tenants t on t.id = e.tenant_id and t.is_active = true
                where e.status = 'queued'
                """ + snapshotPredicate + """
                 order by e.created_at asc, e.id asc
                limit ?
                """, (rs, rowNum) -> new QueuedCarrierExport(
                rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class), rs.getString("slug"),
                rs.getString("display_name"), rs.getObject("case_id", UUID.class), rs.getString("format"),
                rs.getString("payload_snapshot")), limit);
    }

    int markSubmitted(TenantContext tenantContext, UUID exportId, Instant now) {
        return jdbcTemplate.update("""
                update carrier_exports
                set status='submitted', submitted_at=?, failure_reason=null, updated_at=?
                where tenant_id=? and id=? and status in ('generated', 'submitted')
                """, Timestamp.from(now), Timestamp.from(now), tenantContext.tenantId(), exportId);
    }

    int markFailed(TenantContext tenantContext, UUID exportId, String failureReason, Instant now) {
        return jdbcTemplate.update("""
                update carrier_exports
                set status='failed', failure_reason=?, file_path=null, updated_at=?
                where tenant_id=? and id=? and status in ('queued', 'generated', 'submitted')
                """, failureReason, Timestamp.from(now), tenantContext.tenantId(), exportId);
    }

    int markCanceled(TenantContext tenantContext, UUID exportId, Instant now) {
        return jdbcTemplate.update("""
                update carrier_exports
                set status='canceled', failure_reason=null, updated_at=?
                where tenant_id=? and id=? and status in ('queued', 'generated')
                """, Timestamp.from(now), tenantContext.tenantId(), exportId);
    }

    private static CarrierExport map(ResultSet rs) throws SQLException {
        return new CarrierExport(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("case_id", UUID.class), rs.getString("carrier"), rs.getString("format"),
                rs.getString("status"), rs.getString("file_path"), rs.getString("payload_snapshot"),
                instant(rs, "submitted_at"), rs.getString("failure_reason"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static String sql() {
        return """
                select id, tenant_id, case_id, carrier, format, status, file_path,
                       payload_snapshot::text, submitted_at, failure_reason, created_at, updated_at
                from carrier_exports
                """;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    record QueuedCarrierExport(UUID id, UUID tenantId, String tenantSlug, String tenantDisplayName,
            UUID claimId, String format, String payloadSnapshot) {

        TenantContext tenantContext() {
            return TenantContext.api(tenantId, tenantSlug, tenantDisplayName);
        }
    }
}
