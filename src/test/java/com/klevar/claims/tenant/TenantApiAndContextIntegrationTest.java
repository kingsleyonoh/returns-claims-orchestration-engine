package com.klevar.claims.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.common.tenant.TenantContext;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "claims.environment=test",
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
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
@AutoConfigureMockMvc
class TenantApiAndContextIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_tenant_api_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TenantRegistrationService registrationService;

    @Autowired
    private ApiTenantContextResolver apiTenantContextResolver;

    @Autowired
    private SessionTenantContextResolver sessionTenantContextResolver;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
    }

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
    }

    @Test
    void postRegisterCreatesTenantAdminAndDisplaysApiKeyOnce() throws Exception {
        String response = mockMvc.perform(post("/api/tenants/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "Atlas-RMA",
                                  "displayName": "Atlas Returns GmbH",
                                  "legalName": "Atlas Returns GmbH Legal",
                                  "adminEmail": "Ops@Atlas.example",
                                  "adminDisplayName": "Ops Admin",
                                  "adminPasswordHash": "encoded-password-placeholder"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.slug").value("atlas-rma"))
                .andExpect(jsonPath("$.displayName").value("Atlas Returns GmbH"))
                .andExpect(jsonPath("$.adminUserEmail").value("ops@atlas.example"))
                .andExpect(jsonPath("$.apiKey").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String apiKey = objectMapper.readTree(response).get("apiKey").asText();
        String storedHash = jdbcTemplate.queryForObject(
                "select api_key_hash from tenants where slug = 'atlas-rma'",
                String.class);

        assertThat(apiKey).startsWith("rce_");
        assertThat(storedHash).startsWith("sha256$");
        assertThat(storedHash).doesNotContain(apiKey);
    }

    @Test
    void postRegisterRejectsInvalidPayloadAndDuplicateSlug() throws Exception {
        mockMvc.perform(post("/api/tenants/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"","displayName":"","adminEmail":"not-email","adminDisplayName":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.validationErrors[?(@.field == 'slug')]").exists());

        registerTenant("duplicate-tenant");

        mockMvc.perform(post("/api/tenants/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "slug": "Duplicate-Tenant",
                                  "displayName": "Duplicate Tenant",
                                  "adminEmail": "admin@duplicate.example",
                                  "adminDisplayName": "Duplicate Admin"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_REGISTRATION_CONFLICT"));
    }

    @Test
    void apiKeyResolverCachesLookupPerRequestAndScopesDownstreamServices() {
        TenantRegistrationResult tenantA = registerTenant("tenant-a");
        TenantRegistrationResult tenantB = registerTenant("tenant-b");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-API-Key", tenantA.apiKey());

        TenantContext first = apiTenantContextResolver.resolve(request);
        request.removeHeader("X-API-Key");
        request.addHeader("X-API-Key", tenantB.apiKey());
        TenantContext second = apiTenantContextResolver.resolve(request);

        assertThat(first.tenantId()).isEqualTo(tenantA.tenantId());
        assertThat(second.tenantId()).as("second resolve must use the request cache").isEqualTo(tenantA.tenantId());
        assertThat(second.tenantId()).isNotEqualTo(tenantB.tenantId());
        assertThat(second.origin()).isEqualTo(TenantContext.RequestOrigin.API_KEY);
    }

    @Test
    void getMeRequiresApiKeyAndReturnsCurrentTenantProfile() throws Exception {
        TenantRegistrationResult tenant = registerTenant("profile-tenant");

        mockMvc.perform(get("/api/tenants/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(get("/api/tenants/me").header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenant.tenantId().toString()))
                .andExpect(jsonPath("$.slug").value("profile-tenant"))
                .andExpect(jsonPath("$.displayName").value("Sample profile-tenant"))
                .andExpect(jsonPath("$.timezone").value("Europe/London"))
                .andExpect(jsonPath("$.defaultCurrency").value("GBP"))
                .andExpect(jsonPath("$.apiKeyHash").doesNotExist())
                .andExpect(jsonPath("$.apiKey").doesNotExist());
    }

    @Test
    void sessionTenantResolverAcceptsActiveSessionAndRejectsInactiveTenantOrUser() {
        TenantRegistrationResult tenant = registerTenant("session-tenant");
        UUID userId = adminUserId(tenant.tenantId());
        MockHttpServletRequest request = requestWithSession(tenant.tenantId(), userId);

        TenantContext context = sessionTenantContextResolver.resolve(request);

        assertThat(context.tenantId()).isEqualTo(tenant.tenantId());
        assertThat(context.origin()).isEqualTo(TenantContext.RequestOrigin.SESSION);

        jdbcTemplate.update("update tenant_users set is_active=false where id=?", userId);
        assertThatThrownBy(() -> sessionTenantContextResolver.resolve(requestWithSession(tenant.tenantId(), userId)))
                .isInstanceOf(TenantAuthorizationException.class)
                .hasMessageContaining("inactive");

        jdbcTemplate.update("update tenant_users set is_active=true where id=?", userId);
        jdbcTemplate.update("update tenants set is_active=false where id=?", tenant.tenantId());
        assertThatThrownBy(() -> sessionTenantContextResolver.resolve(requestWithSession(tenant.tenantId(), userId)))
                .isInstanceOf(TenantAuthorizationException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void rotateDisplaysNewApiKeyOnceAndInvalidatesOldKey() throws Exception {
        TenantRegistrationResult tenant = registerTenant("rotate-tenant");
        String oldHash = jdbcTemplate.queryForObject(
                "select api_key_hash from tenants where id=?",
                String.class,
                tenant.tenantId());

        String response = mockMvc.perform(post("/api/api-keys/rotate").header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId").value(tenant.tenantId().toString()))
                .andExpect(jsonPath("$.apiKey").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String newApiKey = objectMapper.readTree(response).get("apiKey").asText();
        String newHash = jdbcTemplate.queryForObject(
                "select api_key_hash from tenants where id=?",
                String.class,
                tenant.tenantId());

        assertThat(newApiKey).startsWith("rce_");
        assertThat(newHash).isNotEqualTo(oldHash);
        assertThat(newHash).doesNotContain(newApiKey);

        mockMvc.perform(get("/api/tenants/me").header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mockMvc.perform(get("/api/tenants/me").header("X-API-Key", newApiKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("rotate-tenant"));
    }

    private TenantRegistrationResult registerTenant(String slug) {
        return registrationService.register(new TenantRegistrationRequest(
                slug,
                "Sample " + slug,
                null,
                "admin@" + slug + ".example",
                "Admin " + slug,
                "encoded-password-placeholder",
                null,
                null,
                "test"));
    }

    private UUID adminUserId(UUID tenantId) {
        return jdbcTemplate.queryForObject("select id from tenant_users where tenant_id=?", UUID.class, tenantId);
    }

    private MockHttpServletRequest requestWithSession(UUID tenantId, UUID userId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        HttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenantId);
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, userId);
        request.setSession(session);
        return request;
    }
}
