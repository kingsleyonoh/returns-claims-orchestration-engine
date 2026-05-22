package com.klevar.claims.common.audit;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class AuditLogQueryService {

    private static final int ENTITY_VIEWER_LIMIT = 100;

    private final JdbcTemplate jdbcTemplate;

    public AuditLogQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<AuditLogEntry> listForEntity(TenantContext tenantContext, String entityType, UUID entityId) {
        requireTenant(tenantContext);
        String normalizedType = requireText(entityType, "entityType");
        if (entityId == null) {
            throw new IllegalArgumentException("entityId is required");
        }
        return jdbcTemplate.query("""
                select id, actor_type, actor_id, entity_type, entity_id, action,
                       coalesce(before_state, '{}'::jsonb)::text as before_state,
                       coalesce(after_state, '{}'::jsonb)::text as after_state,
                       created_at
                from audit_log
                where tenant_id = ? and entity_type = ? and entity_id = ?
                order by created_at desc, id desc
                limit ?
                """, (rs, rowNum) -> map(rs), tenantContext.tenantId(), normalizedType, entityId,
                ENTITY_VIEWER_LIMIT);
    }

    private static AuditLogEntry map(ResultSet rs) throws SQLException {
        return new AuditLogEntry(rs.getObject("id", UUID.class), rs.getString("actor_type"),
                rs.getString("actor_id"), rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                rs.getString("action"), rs.getString("before_state"), rs.getString("after_state"),
                rs.getTimestamp("created_at").toInstant());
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

    public record AuditLogEntry(UUID id, String actorType, String actorId, String entityType, UUID entityId,
            String action, String beforeState, String afterState, Instant createdAt) {
    }
}
