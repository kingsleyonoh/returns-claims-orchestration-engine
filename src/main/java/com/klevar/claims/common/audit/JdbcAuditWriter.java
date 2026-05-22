package com.klevar.claims.common.audit;

import java.sql.Timestamp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@Primary
public class JdbcAuditWriter implements AuditWriter {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcAuditWriter(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        if (jdbcTemplate == null || objectMapper == null) {
            throw new IllegalArgumentException("jdbcTemplate and objectMapper are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public void write(AuditEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event is required");
        }
        jdbcTemplate.update("""
                insert into audit_log (
                    tenant_id, actor_type, actor_id, entity_type, entity_id, action,
                    before_state, after_state, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?)
                """,
                event.tenantId(), event.actor().type(), event.actor().id(), event.entityType(), event.entityId(),
                event.action(), json(event.beforeState()), json(event.afterState()),
                Timestamp.from(event.createdAt()), Timestamp.from(event.createdAt()));
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value == null ? java.util.Map.of() : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("audit state must be JSON serializable", ex);
        }
    }
}
