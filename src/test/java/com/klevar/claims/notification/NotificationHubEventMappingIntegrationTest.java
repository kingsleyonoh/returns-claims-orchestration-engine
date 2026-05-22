package com.klevar.claims.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.claim.ClaimTransitionService;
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
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=placeholder-notification-key",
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
class NotificationHubEventMappingIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_notification_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @Autowired
    ClaimTransitionService claimTransitionService;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
    }

    @Test
    void queuesNotificationHubEnvelopeForEnabledTenantClaimLifecycleEvents() {
        TenantRegistrationResult tenant = registerTenant("notify-a");
        enableIntegration(tenant.tenantId(), "notification-hub");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());

        ClaimCase claim = claimCreateService.create(context, new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, null, null, null, null, null,
                null, "Customer parcel is stuck in exception status", "{\"source\":\"test\"}"));
        claimTransitionService.transition(context, claim.id(), new ClaimTransitionService.TransitionCommand(
                "in_review", null));
        ClaimCase resolved = claimTransitionService.transition(context, claim.id(),
                new ClaimTransitionService.TransitionCommand("resolved", "Customer refunded"));

        assertThat(outboxField(tenant.tenantId(), "claim.created", "claimNumber")).isEqualTo(claim.claimNumber());
        assertThat(outboxField(tenant.tenantId(), "claim.created", "caseType")).isEqualTo("delivery_exception");
        assertThat(outboxField(tenant.tenantId(), "claim.created", "status")).isEqualTo("intake");
        assertThat(outboxField(tenant.tenantId(), "claim.resolved", "claimId")).isEqualTo(resolved.id().toString());
        assertThat(outboxField(tenant.tenantId(), "claim.resolved", "status")).isEqualTo("resolved");
        assertThat(outboxField(tenant.tenantId(), "claim.resolved", "resolutionSummary"))
                .isEqualTo("Customer refunded");
        assertThat(outboxCount(tenant.tenantId())).isEqualTo(2);
    }

    @Test
    void doesNotQueueEnvelopeWhenTenantNotificationHubIntegrationIsDisabled() {
        TenantRegistrationResult tenant = registerTenant("notify-b");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());

        claimCreateService.create(context, new ClaimCreateService.CreateClaimCommand(
                null, "failed_attempt", "medium", null, null, null, null, null, null,
                null, "Customer missed the carrier", "{}"));

        assertThat(outboxCount(tenant.tenantId())).isZero();
    }

    @Test
    void doesNotDuplicateTerminalLifecycleEnvelopeWhenStatusTransitionIsReplayed() throws InterruptedException {
        TenantRegistrationResult tenant = registerTenant("notify-c");
        enableIntegration(tenant.tenantId(), "notification-hub");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
        ClaimCase claim = claimCreateService.create(context, new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, null, null, null, null, null,
                null, "Customer parcel is stuck in exception status", "{}"));
        claimTransitionService.transition(context, claim.id(), new ClaimTransitionService.TransitionCommand(
                "in_review", null));
        ClaimCase resolved = claimTransitionService.transition(context, claim.id(),
                new ClaimTransitionService.TransitionCommand("resolved", "Customer refunded"));

        Thread.sleep(10L);
        ClaimCase replayed = claimTransitionService.transition(context, claim.id(),
                new ClaimTransitionService.TransitionCommand("resolved", "Duplicate click"));

        assertThat(replayed.updatedAt()).isEqualTo(resolved.updatedAt());
        assertThat(outboxCount(tenant.tenantId(), "claim.resolved")).isEqualTo(1);
        assertThat(outboxCount(tenant.tenantId())).isEqualTo(2);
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

    private String outboxField(UUID tenantId, String eventType, String field) {
        return jdbcTemplate.queryForObject("""
                select payload ->> ? from notification_outbox
                where tenant_id = ? and event_type = ?
                """, String.class, field, tenantId, eventType);
    }

    private int outboxCount(UUID tenantId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from notification_outbox where tenant_id = ?", Integer.class, tenantId);
    }

    private int outboxCount(UUID tenantId, String eventType) {
        return jdbcTemplate.queryForObject("""
                select count(*) from notification_outbox
                where tenant_id = ? and event_type = ?
                """, Integer.class, tenantId, eventType);
    }
}
