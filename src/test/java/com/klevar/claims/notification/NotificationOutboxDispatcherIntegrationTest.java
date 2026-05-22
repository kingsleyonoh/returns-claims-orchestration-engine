package com.klevar.claims.notification;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.TenantRegistrationRequest;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantRegistrationService;

@Testcontainers
@SpringBootTest(properties = {
        "claims.environment=test",
        "claims.jobs.scheduling-enabled=false",
        "claims.redis-url=redis://localhost:16379",
        "claims.self-registration-enabled=true",
        "claims.security.session-secret=placeholder-session-secret",
        "claims.security.api-key-pepper=placeholder-api-key-pepper",
        "claims.security.admin-bootstrap.email=admin@example.com",
        "claims.security.admin-bootstrap.password=placeholder-admin-password",
        "claims.tenant-defaults.timezone=Europe/London",
        "claims.tenant-defaults.currency=GBP",
        "claims.storage.local-path=./var/storage",
        "claims.integrations.delivery-gateway.enabled=false",
        "claims.integrations.delivery-gateway.redis-url=redis://localhost:16379",
        "claims.integrations.delivery-gateway.stream=tracking:events",
        "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
        "claims.integrations.delivery-gateway.api-url=http://localhost:8081",
        "claims.integrations.delivery-gateway.api-key=",
        "claims.integrations.notification-hub.enabled=true",
        "claims.integrations.notification-hub.api-key=placeholder-notification-hub-key",
        "claims.integrations.workflow-engine.enabled=false",
        "claims.integrations.workflow-engine.url=http://localhost:8091",
        "claims.integrations.workflow-engine.api-key=",
        "claims.integrations.workflow-engine.deadline-escalation-id=placeholder-workflow-id",
        "claims.integrations.workflow-engine.resolution-action-id=placeholder-workflow-id",
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
class NotificationOutboxDispatcherIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");
    private static final WireMockServer NOTIFICATION_HUB = new WireMockServer(0);

    static {
        NOTIFICATION_HUB.start();
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_notification_dispatcher_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("claims.integrations.notification-hub.url", NOTIFICATION_HUB::baseUrl);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @Autowired
    NotificationOutboxDispatcherJob dispatcherJob;

    @BeforeEach
    void cleanDatabaseAndHub() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        NOTIFICATION_HUB.resetAll();
    }

    @AfterAll
    static void stopWireMock() {
        NOTIFICATION_HUB.stop();
    }

    @Test
    void dispatchesPendingClaimLifecycleEventsToNotificationHubAndMarksSent() {
        TenantRegistrationResult tenant = registerTenant("notify-a");
        enableIntegration(tenant.tenantId(), "notification-hub");
        createClaim(tenant, "Dispatch this claim");
        NOTIFICATION_HUB.stubFor(post(urlEqualTo("/api/events"))
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json")));

        int processed = dispatcherJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(outboxStatus(tenant.tenantId())).isEqualTo("sent:1");
        NOTIFICATION_HUB.verify(postRequestedFor(urlEqualTo("/api/events"))
                .withHeader("X-API-Key", equalTo("placeholder-notification-hub-key"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("\"event_type\""))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("claim.created"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("\"event_id\""))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("CLM-000001"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.notMatching("(?s).*rawEvidence.*")));
    }

    @Test
    void recordsFailedNotificationDispatchWithExponentialBackoffForRetry() {
        TenantRegistrationResult tenant = registerTenant("notify-b");
        enableIntegration(tenant.tenantId(), "notification-hub");
        createClaim(tenant, "Backoff this claim");
        NOTIFICATION_HUB.stubFor(post(urlEqualTo("/api/events"))
                .willReturn(aResponse().withStatus(500).withHeader("Content-Type", "application/json")));

        int firstAttempt = dispatcherJob.runOnce();
        makeOutboxDueNow(tenant.tenantId());
        int secondAttempt = dispatcherJob.runOnce();

        assertThat(firstAttempt).isEqualTo(1);
        assertThat(secondAttempt).isEqualTo(1);
        assertThat(outboxStatus(tenant.tenantId())).isEqualTo("failed:2");
        assertThat(nextAttemptAt(tenant.tenantId())).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
    }

    @Test
    void disabledTenantOutboxBacklogDoesNotStarveEnabledTenantDispatch() {
        TenantRegistrationResult disabledTenant = registerTenant("notify-disabled");
        insertDisabledTenantOutboxBacklog(disabledTenant.tenantId());
        TenantRegistrationResult enabledTenant = registerTenant("notify-enabled");
        enableIntegration(enabledTenant.tenantId(), "notification-hub");
        createClaim(enabledTenant, "Enabled tenant must still dispatch");
        NOTIFICATION_HUB.stubFor(post(urlEqualTo("/api/events"))
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json")));

        int processed = dispatcherJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(outboxStatus(enabledTenant.tenantId())).isEqualTo("sent:1");
        assertThat(pendingOutboxCount(disabledTenant.tenantId())).isEqualTo(25);
        NOTIFICATION_HUB.verify(postRequestedFor(urlEqualTo("/api/events"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("Enabled tenant")));
    }

    private TenantRegistrationResult registerTenant(String slug) {
        return registrationService.register(new TenantRegistrationRequest(
                slug, "Sample " + slug, "Legal " + slug, "admin@" + slug + ".example",
                "Admin " + slug, "encoded-password-placeholder", null, null, "test"));
    }

    private void enableIntegration(UUID tenantId, String integrationName) {
        jdbcTemplate.update("""
                insert into integration_settings (tenant_id, integration_name, enabled, created_at, updated_at)
                values (?, ?, true, now(), now())
                """, tenantId, integrationName);
    }

    private void createClaim(TenantRegistrationResult tenant, String summary) {
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
        claimCreateService.create(context, new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, null, null, null, null, null, null, summary, "{}"));
    }

    private void insertDisabledTenantOutboxBacklog(UUID tenantId) {
        for (int index = 0; index < 25; index++) {
            jdbcTemplate.update("""
                    insert into notification_outbox (
                        tenant_id, event_type, event_id, payload, status, attempts, created_at, updated_at
                    ) values (?, 'claim.created', ?, ?::jsonb, 'pending', 0, ?, ?)
                    """, tenantId, "disabled-event-" + index, "{\"summary\":\"disabled backlog\"}",
                    Timestamp.from(NOW.minusSeconds(120 - index)), Timestamp.from(NOW.minusSeconds(120 - index)));
        }
    }

    private String outboxStatus(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select status || ':' || attempts from notification_outbox where tenant_id = ?
                """, String.class, tenantId);
    }

    private void makeOutboxDueNow(UUID tenantId) {
        jdbcTemplate.update("""
                update notification_outbox set next_attempt_at = ?, updated_at = ? where tenant_id = ?
                """, Timestamp.from(NOW), Timestamp.from(NOW), tenantId);
    }

    private Instant nextAttemptAt(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select next_attempt_at from notification_outbox where tenant_id = ?
                """, Timestamp.class, tenantId).toInstant();
    }

    private int pendingOutboxCount(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select count(*) from notification_outbox where tenant_id = ? and status = 'pending'
                """, Integer.class, tenantId);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
