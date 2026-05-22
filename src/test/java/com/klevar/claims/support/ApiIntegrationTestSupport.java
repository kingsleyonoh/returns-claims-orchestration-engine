package com.klevar.claims.support;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.tenant.TenantRegistrationRequest;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantRegistrationService;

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
public abstract class ApiIntegrationTestSupport {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_api_support_test")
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
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    private TenantRegistrationService registrationService;

    @BeforeEach
    void cleanDatabase() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
    }

    protected TenantRegistrationResult registerTenant(String slug) {
        return registrationService.register(new TenantRegistrationRequest(
                slug,
                "Sample " + slug,
                "Legal " + slug,
                "admin@" + slug + ".example",
                "Admin " + slug,
                "encoded-password-placeholder",
                null,
                null,
                "test"));
    }

    protected UUID adminUserId(UUID tenantId) {
        return jdbcTemplate.queryForObject("select id from tenant_users where tenant_id=?", UUID.class, tenantId);
    }
}
