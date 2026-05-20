package com.klevar.claims.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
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
        "claims.integrations.notification-hub.enabled=false",
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=",
        "claims.integrations.workflow-engine.enabled=false",
        "claims.integrations.workflow-engine.url=http://localhost:8091",
        "claims.integrations.workflow-engine.api-key=",
        "claims.integrations.workflow-engine.deadline-escalation-id=placeholder-workflow-id",
        "claims.integrations.workflow-engine.resolution-action-id=placeholder-workflow-id",
        "claims.integrations.dispute-workbench.enabled=true",
        "claims.integrations.dispute-workbench.api-key=placeholder-dispute-workbench-key",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
@AutoConfigureMockMvc
class DisputeWorkbenchIntegrationTest {

    private static final WireMockServer DISPUTE_WORKBENCH = new WireMockServer(0);

    static {
        DISPUTE_WORKBENCH.start();
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_dispute_workbench_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("claims.integrations.dispute-workbench.url", DISPUTE_WORKBENCH::baseUrl);
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @BeforeEach
    void cleanDatabaseAndWorkbench() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        DISPUTE_WORKBENCH.resetAll();
    }

    @AfterAll
    static void stopWireMock() {
        DISPUTE_WORKBENCH.stop();
    }

    @Test
    void createsWorkbenchExceptionWhenEnabledClaimIsRejected() throws Exception {
        TenantRegistrationResult tenant = registerTenant("dispute-rejected");
        enableIntegration(tenant.tenantId(), "dispute-workbench");
        UUID claimId = createClaim(tenant, "Carrier rejected reimbursement");
        stubExceptionCreated("dw-rejected-1", 201);

        transition(tenant, claimId, "in_review").andExpect(status().isOk());
        transition(tenant, claimId, "rejected")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("rejected"));

        DISPUTE_WORKBENCH.verify(postRequestedFor(urlEqualTo("/api/exceptions"))
                .withHeader("X-API-Key", equalTo("placeholder-dispute-workbench-key"))
                .withRequestBody(containing("rejected_claim"))
                .withRequestBody(containing(claimId.toString()))
                .withRequestBody(containing("Carrier rejected reimbursement")));
    }

    @Test
    void createsWorkbenchExceptionWhenEscalateDisputeActionIsQueued() throws Exception {
        TenantRegistrationResult tenant = registerTenant("dispute-action");
        enableIntegration(tenant.tenantId(), "dispute-workbench");
        UUID claimId = createClaim(tenant, "Customer disputes refund decision");
        stubExceptionCreated("dw-action-1", 201);

        mockMvc.perform(post("/api/claims/{id}/actions", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"escalate_dispute","idempotencyKey":"dispute-action-1",
                                 "payload":{"reason":"customer_conflict"}}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.actionType").value("escalate_dispute"));

        DISPUTE_WORKBENCH.verify(postRequestedFor(urlEqualTo("/api/exceptions"))
                .withRequestBody(containing("disputed_claim"))
                .withRequestBody(containing(claimId.toString()))
                .withRequestBody(containing("customer_conflict")));
    }

    @Test
    void disabledTenantDoesNotCreateWorkbenchException() throws Exception {
        TenantRegistrationResult tenant = registerTenant("dispute-disabled");
        UUID claimId = createClaim(tenant, "Rejected but integration off");
        stubExceptionCreated("dw-disabled", 201);

        transition(tenant, claimId, "in_review").andExpect(status().isOk());
        transition(tenant, claimId, "rejected").andExpect(status().isOk());

        DISPUTE_WORKBENCH.verify(0, postRequestedFor(urlEqualTo("/api/exceptions")));
    }

    @Test
    void workbenchFailurePreventsRejectedTransitionFromBeingCommitted() throws Exception {
        TenantRegistrationResult tenant = registerTenant("dispute-failure");
        enableIntegration(tenant.tenantId(), "dispute-workbench");
        UUID claimId = createClaim(tenant, "Do not commit if external exception fails");
        stubExceptionCreated("ignored", 500);

        transition(tenant, claimId, "in_review").andExpect(status().isOk());
        transition(tenant, claimId, "rejected").andExpect(status().is5xxServerError());

        assertThat(claimStatus(tenant.tenantId(), claimId)).isEqualTo("in_review");
    }

    private org.springframework.test.web.servlet.ResultActions transition(
            TenantRegistrationResult tenant, UUID claimId, String status) throws Exception {
        return mockMvc.perform(post("/api/claims/{id}/transition", claimId)
                .header("X-API-Key", tenant.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"%s\"}".formatted(status)));
    }

    private void stubExceptionCreated(String exceptionId, int status) {
        DISPUTE_WORKBENCH.stubFor(com.github.tomakehurst.wiremock.client.WireMock.post(urlEqualTo("/api/exceptions"))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json")
                        .withBody("{\"exceptionId\":\"" + exceptionId + "\"}")));
    }

    private TenantRegistrationResult registerTenant(String slug) {
        return registrationService.register(new TenantRegistrationRequest(
                slug, "Sample " + slug, "Legal " + slug, "admin@" + slug + ".example",
                "Admin " + slug, "encoded-password-placeholder", null, null, "test"));
    }

    private UUID createClaim(TenantRegistrationResult tenant, String summary) {
        return claimCreateService.create(context(tenant), new ClaimCreateService.CreateClaimCommand(
                null, "carrier_reimbursement", "high", null, null, null, null, null, null, null, summary, "{}"))
                .id();
    }

    private TenantContext context(TenantRegistrationResult tenant) {
        return TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private void enableIntegration(UUID tenantId, String integrationName) {
        jdbcTemplate.update("""
                insert into integration_settings (tenant_id, integration_name, enabled, created_at, updated_at)
                values (?, ?, true, now(), now())
                """, tenantId, integrationName);
    }

    private String claimStatus(UUID tenantId, UUID claimId) {
        return jdbcTemplate.queryForObject("select status from claim_cases where tenant_id = ? and id = ?",
                String.class, tenantId, claimId);
    }
}
