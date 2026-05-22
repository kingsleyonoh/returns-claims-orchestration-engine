package com.klevar.claims.notification;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.integration.IntegrationTenantService;
import com.klevar.claims.observability.ObservabilityMetrics;

@Component
public class NotificationOutboxDispatcherJob {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationOutboxDispatcherJob.class);

    private static final String LOCK_NAME = "notification-outbox-dispatcher";
    private static final String INTEGRATION_NAME = "notification-hub";
    private static final int BATCH_SIZE = 25;

    private final ClaimsRuntimeProperties.NotificationHub properties;
    private final JdbcTemplate jdbcTemplate;
    private final NotificationHubDispatchClient dispatchClient;
    private final IntegrationTenantService tenantService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ObservabilityMetrics metrics;

    public NotificationOutboxDispatcherJob(ClaimsRuntimeProperties runtimeProperties, JdbcTemplate jdbcTemplate,
            NotificationHubDispatchClient dispatchClient, IntegrationTenantService tenantService,
            DatabaseLockManager lockManager, TransactionTemplate transactionTemplate, ObjectMapper objectMapper,
            Clock clock, ObservabilityMetrics metrics) {
        this.properties = runtimeProperties.integrations().notificationHub();
        this.jdbcTemplate = jdbcTemplate;
        this.dispatchClient = dispatchClient;
        this.tenantService = tenantService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.metrics = metrics;
    }

    public int runOnce() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            return dispatchDueRows();
        });
        return processed == null ? 0 : processed;
    }

    private int dispatchDueRows() {
        int processed = 0;
        for (OutboxRow row : dueRows()) {
            if (tenantService.enabledTenant(row.tenantId(), INTEGRATION_NAME).isEmpty()) {
                continue;
            }
            processed++;
            try {
                dispatchClient.dispatch(row.envelope());
                markSent(row.id(), row.tenantId(), row.attempts());
            } catch (RuntimeException ex) {
                LOGGER.warn("Notification Hub dispatch failed for outbox row {}", row.id(), ex);
                markFailed(row.id(), row.tenantId(), row.attempts());
                metrics.recordNotificationFailure(INTEGRATION_NAME);
            }
        }
        return processed;
    }

    private List<OutboxRow> dueRows() {
        return jdbcTemplate.query("""
                select o.id, o.tenant_id, o.event_type, o.event_id, o.payload::text, o.attempts
                from notification_outbox o
                join tenants t on t.id = o.tenant_id and t.is_active = true
                join integration_settings s on s.tenant_id = o.tenant_id
                    and s.integration_name = ? and s.enabled = true
                where o.status in ('pending', 'failed')
                  and (o.next_attempt_at is null or o.next_attempt_at <= ?)
                order by o.created_at asc, o.id asc
                limit ?
                """, (rs, rowNum) -> map(rs), INTEGRATION_NAME, Timestamp.from(Instant.now(clock)), BATCH_SIZE);
    }

    private OutboxRow map(ResultSet rs) throws SQLException {
        return new OutboxRow(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getString("event_type"), rs.getString("event_id"), json(rs.getString("payload")),
                rs.getInt("attempts"));
    }

    private JsonNode json(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("notification payload must be valid JSON", ex);
        }
    }

    private void markSent(UUID id, UUID tenantId, int previousAttempts) {
        jdbcTemplate.update("""
                update notification_outbox
                set status = 'sent', attempts = ?, next_attempt_at = null, updated_at = ?
                where id = ? and tenant_id = ?
                """, previousAttempts + 1, now(), id, tenantId);
    }

    private void markFailed(UUID id, UUID tenantId, int previousAttempts) {
        int attempts = previousAttempts + 1;
        jdbcTemplate.update("""
                update notification_outbox
                set status = 'failed', attempts = ?, next_attempt_at = ?, updated_at = ?
                where id = ? and tenant_id = ?
                """, attempts, Timestamp.from(Instant.now(clock).plus(backoff(attempts))), now(), id, tenantId);
    }

    private Duration backoff(int attempts) {
        long minutes = 1L << Math.min(Math.max(attempts - 1, 0), 10);
        return Duration.ofMinutes(minutes);
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }

    private record OutboxRow(UUID id, UUID tenantId, String eventType, String eventId, JsonNode payload, int attempts) {

        NotificationHubEventEnvelope envelope() {
            return new NotificationHubEventEnvelope(eventType, eventId, payload);
        }
    }
}
