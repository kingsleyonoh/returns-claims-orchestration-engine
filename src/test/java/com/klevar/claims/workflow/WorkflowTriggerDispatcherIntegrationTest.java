package com.klevar.claims.workflow;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.resolution.ResolutionActionService;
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
        "claims.integrations.notification-hub.enabled=false",
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=",
        "claims.integrations.workflow-engine.enabled=true",
        "claims.integrations.workflow-engine.api-key=placeholder-workflow-engine-key",
        "claims.integrations.workflow-engine.deadline-escalation-id=deadline-123",
        "claims.integrations.workflow-engine.resolution-action-id=resolution-123",
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
class WorkflowTriggerDispatcherIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");
    private static final WireMockServer WORKFLOW_ENGINE = new WireMockServer(0);

    static {
        WORKFLOW_ENGINE.start();
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_workflow_dispatcher_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("claims.integrations.workflow-engine.url", WORKFLOW_ENGINE::baseUrl);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @Autowired
    ResolutionActionService resolutionActionService;

    @Autowired
    WorkflowTriggerDispatcherJob dispatcherJob;

    @Autowired
    ObjectMapper objectMapper;

    @BeforeEach
    void cleanDatabaseAndWorkflowEngine() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        WORKFLOW_ENGINE.resetAll();
    }

    @AfterAll
    static void stopWireMock() {
        WORKFLOW_ENGINE.stop();
    }

    @Test
    void dispatchesDeadlineEscalationTriggersToConfiguredWorkflow() {
        TenantRegistrationResult tenant = registerTenant("workflow-a");
        enableIntegration(tenant.tenantId(), "workflow-engine");
        ClaimCase claim = createClaim(tenant, "Escalate this claim");
        insertTrigger(tenant.tenantId(), claim.id(), "deadline_escalation", "{\"reason\":\"carrier_deadline\"}");
        stubWorkflow("deadline-123", "deadline-exec-1", 202);

        int processed = dispatcherJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(triggerState(tenant.tenantId())).isEqualTo("triggered:deadline-exec-1");
        WORKFLOW_ENGINE.verify(postRequestedFor(urlEqualTo("/api/workflows/deadline-123/executions"))
                .withHeader("X-API-Key", equalTo("placeholder-workflow-engine-key"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing("deadline_escalation"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing(claim.id().toString())));
    }

    @Test
    void queuesResolutionActionPlaybookTriggersOnlyWhenWorkflowIntegrationIsEnabled() throws Exception {
        TenantRegistrationResult enabledTenant = registerTenant("workflow-b");
        enableIntegration(enabledTenant.tenantId(), "workflow-engine");
        ClaimCase enabledClaim = createClaim(enabledTenant, "Refund this claim");
        TenantRegistrationResult disabledTenant = registerTenant("workflow-c");
        ClaimCase disabledClaim = createClaim(disabledTenant, "Do not trigger this claim");

        resolutionActionService.queue(context(enabledTenant), enabledClaim.id(),
                new ResolutionActionService.QueueCommand("refund", "refund-key-1",
                        objectMapper.readTree("{\"amount\":1250}"), null));
        resolutionActionService.queue(context(disabledTenant), disabledClaim.id(),
                new ResolutionActionService.QueueCommand("refund", "refund-key-2",
                        objectMapper.readTree("{\"amount\":2500}"), null));

        assertThat(countTriggers(enabledTenant.tenantId())).isEqualTo(1);
        assertThat(countTriggers(disabledTenant.tenantId())).isZero();
        assertThat(triggerType(enabledTenant.tenantId())).isEqualTo("resolution_action");
    }

    @Test
    void recordsFailedWorkflowTriggerWithoutMarkingItTriggered() {
        TenantRegistrationResult tenant = registerTenant("workflow-d");
        enableIntegration(tenant.tenantId(), "workflow-engine");
        ClaimCase claim = createClaim(tenant, "Fail workflow claim");
        insertTrigger(tenant.tenantId(), claim.id(), "resolution_action", "{\"actionType\":\"refund\"}");
        stubWorkflow("resolution-123", "ignored", 500);

        int processed = dispatcherJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(triggerState(tenant.tenantId())).isEqualTo("failed:null");
    }

    @Test
    void disabledTenantTriggerBacklogDoesNotStarveEnabledTenantTrigger() {
        TenantRegistrationResult disabledTenant = registerTenant("workflow-disabled");
        ClaimCase disabledClaim = createClaim(disabledTenant, "Disabled tenant backlog");
        insertDisabledTenantTriggerBacklog(disabledTenant.tenantId(), disabledClaim.id());
        TenantRegistrationResult enabledTenant = registerTenant("workflow-enabled");
        enableIntegration(enabledTenant.tenantId(), "workflow-engine");
        ClaimCase enabledClaim = createClaim(enabledTenant, "Enabled trigger must still dispatch");
        insertTrigger(enabledTenant.tenantId(), enabledClaim.id(), "resolution_action", "{\"actionType\":\"refund\"}");
        stubWorkflow("resolution-123", "enabled-exec-1", 202);

        int processed = dispatcherJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(triggerState(enabledTenant.tenantId())).isEqualTo("triggered:enabled-exec-1");
        assertThat(pendingTriggerCount(disabledTenant.tenantId())).isEqualTo(25);
        WORKFLOW_ENGINE.verify(postRequestedFor(urlEqualTo("/api/workflows/resolution-123/executions"))
                .withRequestBody(com.github.tomakehurst.wiremock.client.WireMock.containing(enabledClaim.id().toString())));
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

    private ClaimCase createClaim(TenantRegistrationResult tenant, String summary) {
        return claimCreateService.create(context(tenant), new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, null, null, null, null, null, null, summary, "{}"));
    }

    private TenantContext context(TenantRegistrationResult tenant) {
        return TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private void insertTrigger(UUID tenantId, UUID claimId, String triggerType, String payload) {
        insertTrigger(tenantId, claimId, triggerType, payload, NOW);
    }

    private void insertTrigger(UUID tenantId, UUID claimId, String triggerType, String payload, Instant createdAt) {
        jdbcTemplate.update("""
                insert into workflow_triggers (
                    tenant_id, case_id, trigger_type, status, payload, created_at, updated_at
                ) values (?, ?, ?, 'pending', ?::jsonb, ?, ?)
                """, tenantId, claimId, triggerType, payload, Timestamp.from(createdAt), Timestamp.from(createdAt));
    }

    private void insertDisabledTenantTriggerBacklog(UUID tenantId, UUID claimId) {
        for (int index = 0; index < 25; index++) {
            insertTrigger(tenantId, claimId, "resolution_action", "{\"actionType\":\"refund\"}",
                    NOW.minusSeconds(120 - index));
        }
    }

    private void stubWorkflow(String workflowId, String executionId, int status) {
        WORKFLOW_ENGINE.stubFor(post(urlEqualTo("/api/workflows/" + workflowId + "/executions"))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                        .withBody("{\"executionId\":\"" + executionId + "\"}")));
    }

    private String triggerState(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select status || ':' || coalesce(external_execution_id, 'null')
                from workflow_triggers where tenant_id = ?
                """, String.class, tenantId);
    }

    private int countTriggers(UUID tenantId) {
        return jdbcTemplate.queryForObject("select count(*) from workflow_triggers where tenant_id = ?",
                Integer.class, tenantId);
    }

    private String triggerType(UUID tenantId) {
        return jdbcTemplate.queryForObject("select trigger_type from workflow_triggers where tenant_id = ?",
                String.class, tenantId);
    }

    private int pendingTriggerCount(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select count(*) from workflow_triggers where tenant_id = ? and status = 'pending'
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
