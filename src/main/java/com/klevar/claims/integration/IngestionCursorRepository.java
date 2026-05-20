package com.klevar.claims.integration;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class IngestionCursorRepository {

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    IngestionCursorRepository(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    Optional<String> lastMessageId(UUID tenantId, String sourceName, String consumerGroup) {
        return jdbcTemplate.query("""
                select last_message_id from ingestion_cursors
                where tenant_id = ? and source_name = ? and consumer_group = ?
                """, (rs, rowNum) -> rs.getString("last_message_id"), tenantId, sourceName, consumerGroup)
                .stream().findFirst();
    }

    void advance(UUID tenantId, String sourceName, String consumerGroup, String lastMessageId) {
        String id = requireText(lastMessageId, "lastMessageId");
        Instant now = Instant.now(clock);
        jdbcTemplate.update("""
                insert into ingestion_cursors (
                    tenant_id, source_name, consumer_group, last_message_id, last_seen_at, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?)
                on conflict (tenant_id, source_name, consumer_group) do update set
                    last_message_id = excluded.last_message_id,
                    last_seen_at = excluded.last_seen_at,
                    updated_at = excluded.updated_at
                """, tenantId, requireText(sourceName, "sourceName"), requireText(consumerGroup, "consumerGroup"), id,
                Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
    }

    private String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }
}
