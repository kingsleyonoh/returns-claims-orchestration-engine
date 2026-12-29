package com.klevar.claims.notification;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.IntegrationTenantService;

@Service
public class NotificationOutboxService {

    private static final String INTEGRATION_NAME = "notification-hub";

    private final JdbcTemplate jdbcTemplate;
    private final ClaimsRuntimeProperties.NotificationHub properties;
    private final IntegrationTenantService tenantService;
    private final NotificationHubEventMapper mapper;
    private final Clock clock;

    public NotificationOutboxService(JdbcTemplate jdbcTemplate, ClaimsRuntimeProperties runtimeProperties,
            IntegrationTenantService tenantService, NotificationHubEventMapper mapper, Clock clock) {
        if (jdbcTemplate == null || runtimeProperties == null || tenantService == null || mapper == null
                || clock == null) {
            throw new IllegalArgumentException("notification outbox dependencies are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.properties = runtimeProperties.integrations().notificationHub();
        this.tenantService = tenantService;
        this.mapper = mapper;
        this.clock = clock;
    }

    public boolean isEnabledForTenant(TenantContext tenantContext) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return false;
        }
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
        return tenantService.enabledTenant(tenantContext.tenantId(), INTEGRATION_NAME).isPresent();
    }

    public boolean enqueueClaimLifecycleEvent(TenantContext tenantContext, String eventType, ClaimCase claim) {
        if (!isEnabledForTenant(tenantContext)) {
            return false;
        }
        return enqueueClaimLifecycleEventForEnabledTenant(tenantContext, eventType, claim);
    }

    public boolean enqueueClaimLifecycleEventForEnabledTenant(
            TenantContext tenantContext, String eventType, ClaimCase claim) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return false;
        }
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
        NotificationHubEventEnvelope envelope = mapper.map(eventType, claim);
        Instant now = Instant.now(clock);
        int inserted = jdbcTemplate.update("""
                insert into notification_outbox (
                    tenant_id, event_type, event_id, payload, status, created_at, updated_at
                ) values (?, ?, ?, ?::jsonb, 'pending', ?, ?)
                on conflict (tenant_id, event_id) do nothing
                """, tenantContext.tenantId(), envelope.eventType(), envelope.eventId(), envelope.payload().toString(),
                Timestamp.from(now), Timestamp.from(now));
        return inserted == 1;
    }
}
