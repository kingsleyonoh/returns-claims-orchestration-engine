package com.klevar.claims.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.claim.ClaimCase;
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
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=placeholder-notification-hub-key",
        "claims.integrations.workflow-engine.enabled=true",
        "claims.integrations.workflow-engine.url=http://localhost:8091",
        "claims.integrations.workflow-engine.api-key=placeholder-workflow-engine-key",
        "claims.integrations.workflow-engine.deadline-escalation-id=deadline-123",
        "claims.integrations.workflow-engine.resolution-action-id=resolution-123",
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
class CaseEscalationJobsIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_operations_jobs_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    static {
        POSTGRES.start();
        System.setProperty("spring.datasource.url", POSTGRES.getJdbcUrl());
        System.setProperty("spring.datasource.username", POSTGRES.getUsername());
        System.setProperty("spring.datasource.password", POSTGRES.getPassword());
        System.setProperty("claims.database-url", POSTGRES.getJdbcUrl());
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @Autowired
    CaseDeadlineScannerJob deadlineScannerJob;

    @Autowired
    StaleCaseEscalatorJob staleCaseEscalatorJob;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
    }

    @Test
    void scannerQueuesDeadlineWarningNotificationsAndWorkflowOncePerTenantCase() {
        TenantRegistrationResult tenant = registerTenant("deadline-tenant");
        enableIntegration(tenant.tenantId(), "notification-hub");
        enableIntegration(tenant.tenantId(), "workflow-engine");
        ClaimCase due = createClaim(tenant, "Deadline soon", NOW.plusSeconds(60 * 60));
        ClaimCase later = createClaim(tenant, "Deadline later", NOW.plusSeconds(60 * 60 * 30));

        int firstRun = deadlineScannerJob.runOnce();
        int secondRun = deadlineScannerJob.runOnce();

        assertThat(firstRun).isEqualTo(1);
        assertThat(secondRun).isZero();
        assertThat(outboxCount(tenant.tenantId(), "claim.deadline_approaching")).isEqualTo(1);
        assertThat(triggerCount(tenant.tenantId(), due.id(), "deadline_escalation")).isEqualTo(1);
        assertThat(triggerCount(tenant.tenantId(), later.id(), "deadline_escalation")).isZero();
        assertThat(workflowPayload(tenant.tenantId(), due.id())).contains("carrier_deadline");
    }

    @Test
    void staleEscalatorPromotesInactiveOpenCasesWithoutTouchingRecentCases() {
        TenantRegistrationResult tenant = registerTenant("stale-tenant");
        enableIntegration(tenant.tenantId(), "notification-hub");
        enableIntegration(tenant.tenantId(), "workflow-engine");
        ClaimCase stale = createClaim(tenant, "Stale waiting evidence", null);
        ClaimCase recent = createClaim(tenant, "Recent waiting evidence", null);
        makeWaitingEvidence(stale.id(), tenant.tenantId(), NOW.minusSeconds(80 * 60 * 60));
        makeWaitingEvidence(recent.id(), tenant.tenantId(), NOW.minusSeconds(2 * 60 * 60));

        int escalated = staleCaseEscalatorJob.runOnce();
        int duplicateRun = staleCaseEscalatorJob.runOnce();

        assertThat(escalated).isEqualTo(1);
        assertThat(duplicateRun).isZero();
        assertThat(priority(tenant.tenantId(), stale.id())).isEqualTo("urgent");
        assertThat(priority(tenant.tenantId(), recent.id())).isEqualTo("high");
        assertThat(outboxCount(tenant.tenantId(), "claim.evidence_needed")).isEqualTo(1);
        assertThat(workflowPayload(tenant.tenantId(), stale.id())).contains("stale_case");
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

    private ClaimCase createClaim(TenantRegistrationResult tenant, String summary, Instant carrierDeadline) {
        return claimCreateService.create(context(tenant), new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, carrierDeadline, null, null, null, null, null,
                summary, "{}"));
    }

    private TenantContext context(TenantRegistrationResult tenant) {
        return TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private void makeWaitingEvidence(UUID claimId, UUID tenantId, Instant updatedAt) {
        jdbcTemplate.update("""
                update claim_cases set status='waiting_evidence', updated_at=? where id=? and tenant_id=?
                """, Timestamp.from(updatedAt), claimId, tenantId);
    }

    private int outboxCount(UUID tenantId, String eventType) {
        return jdbcTemplate.queryForObject("""
                select count(*) from notification_outbox where tenant_id=? and event_type=?
                """, Integer.class, tenantId, eventType);
    }

    private int triggerCount(UUID tenantId, UUID claimId, String triggerType) {
        return jdbcTemplate.queryForObject("""
                select count(*) from workflow_triggers where tenant_id=? and case_id=? and trigger_type=?
                """, Integer.class, tenantId, claimId, triggerType);
    }

    private String workflowPayload(UUID tenantId, UUID claimId) {
        return jdbcTemplate.queryForObject("""
                select payload::text from workflow_triggers where tenant_id=? and case_id=?
                """, String.class, tenantId, claimId);
    }

    private String priority(UUID tenantId, UUID claimId) {
        return jdbcTemplate.queryForObject("""
                select priority from claim_cases where tenant_id=? and id=?
                """, String.class, tenantId, claimId);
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
