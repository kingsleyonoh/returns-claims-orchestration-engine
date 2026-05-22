package com.klevar.claims.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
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
class TenantRegistrationServiceIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_registration_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Autowired
    private TenantRegistrationService registrationService;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ClaimsRuntimeProperties properties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    void enabledRegistrationCreatesTenantAdminAndDisplaysApiKeyOnce() {
        TenantRegistrationResult result = registrationService.register(new TenantRegistrationRequest(
                "Atlas-RMA",
                "Atlas Returns GmbH",
                "Atlas Returns GmbH Legal",
                "Ops@Atlas.example",
                "Ops Admin",
                "encoded-password-placeholder",
                null,
                null,
                "api"));

        assertThat(result.tenantId()).isNotNull();
        assertThat(result.slug()).isEqualTo("atlas-rma");
        assertThat(result.apiKey()).startsWith("rce_");
        assertThat(result.apiKey()).doesNotContain("placeholder-api-key-pepper");

        String storedHash = jdbcTemplate.queryForObject(
                "select api_key_hash from tenants where id = ?",
                String.class,
                result.tenantId());
        assertThat(storedHash).isNotBlank();
        assertThat(storedHash).isNotEqualTo(result.apiKey());
        assertThat(apiKeyService.matches(result.apiKey(), storedHash)).isTrue();

        var tenant = jdbcTemplate.queryForMap("select * from tenants where id = ?", result.tenantId());
        assertThat(tenant.get("slug")).isEqualTo("atlas-rma");
        assertThat(tenant.get("display_name")).isEqualTo("Atlas Returns GmbH");
        assertThat(tenant.get("legal_name")).isEqualTo("Atlas Returns GmbH Legal");
        assertThat(tenant.get("timezone")).isEqualTo("Europe/London");
        assertThat(tenant.get("default_currency")).isEqualTo("GBP");
        assertThat(tenant.get("self_registration_source")).isEqualTo("api");

        var user = jdbcTemplate.queryForMap("select * from tenant_users where tenant_id = ?", result.tenantId());
        assertThat(user.get("email")).isEqualTo("ops@atlas.example");
        assertThat(user.get("display_name")).isEqualTo("Ops Admin");
        assertThat(user.get("role")).isEqualTo("admin");
        assertThat(user.get("password_hash")).isEqualTo("encoded-password-placeholder");
    }

    @Test
    void disabledSelfRegistrationRejectsRequestBeforeWritingRows() {
        TenantRegistrationService disabledService = new TenantRegistrationService(
                disabledRegistrationProperties(),
                jdbcTemplate,
                apiKeyService,
                fixedClock());

        assertThatThrownBy(() -> disabledService.register(sampleRequest("blocked-tenant")))
                .isInstanceOf(TenantRegistrationDisabledException.class)
                .hasMessage("Tenant self-registration is disabled");

        Integer tenantCount = jdbcTemplate.queryForObject("select count(*) from tenants", Integer.class);
        assertThat(tenantCount).isZero();
    }

    @Test
    void registrationRejectsDuplicateSlugWithoutDisplayingAnotherKey() {
        registrationService.register(sampleRequest("duplicate-tenant"));

        assertThatThrownBy(() -> registrationService.register(sampleRequest("Duplicate-Tenant")))
                .isInstanceOf(TenantRegistrationConflictException.class)
                .hasMessageContaining("slug already exists");

        Integer tenantCount = jdbcTemplate.queryForObject("select count(*) from tenants", Integer.class);
        assertThat(tenantCount).isEqualTo(1);
    }

    @Test
    void apiKeyHashUsesConfiguredPepperAndNeverPersistsRawKey() {
        TenantRegistrationResult result = registrationService.register(sampleRequest("pepper-check"));
        String storedHash = jdbcTemplate.queryForObject(
                "select api_key_hash from tenants where id = ?",
                String.class,
                result.tenantId());

        String hashWithDifferentPepper = ApiKeyService.hash(result.apiKey(), "different-pepper");

        assertThat(storedHash).startsWith("sha256$");
        assertThat(storedHash).isNotEqualTo(hashWithDifferentPepper);
        assertThat(storedHash).doesNotContain(result.apiKey());
        assertThat(apiKeyService.matches(result.apiKey(), storedHash)).isTrue();
    }

    private TenantRegistrationRequest sampleRequest(String slug) {
        return new TenantRegistrationRequest(
                slug,
                "Sample Tenant",
                null,
                "admin@" + slug.toLowerCase() + ".example",
                "Sample Admin",
                null,
                "UTC",
                "USD",
                "api");
    }

    private ClaimsRuntimeProperties disabledRegistrationProperties() {
        return new ClaimsRuntimeProperties(
                properties.environment(),
                properties.databaseUrl(),
                properties.redisUrl(),
                false,
                properties.security(),
                properties.tenantDefaults(),
                properties.storage(),
                properties.integrations(),
                properties.observability());
    }

    private Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-05-18T12:00:00Z"), ZoneOffset.UTC);
    }
}
