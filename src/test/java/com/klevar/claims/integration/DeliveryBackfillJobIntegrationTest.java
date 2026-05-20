package com.klevar.claims.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterAll;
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

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentManualCreateService;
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
        "claims.integrations.delivery-gateway.enabled=true",
        "claims.integrations.delivery-gateway.redis-url=redis://localhost:16379",
        "claims.integrations.delivery-gateway.stream=tracking:events",
        "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
        "claims.integrations.delivery-gateway.api-key=placeholder-delivery-gateway-key",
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
class DeliveryBackfillJobIntegrationTest {

    static final WireMockServer DELIVERY_GATEWAY = new WireMockServer(0);

    static {
        DELIVERY_GATEWAY.start();
    }

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_backfill_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("claims.integrations.delivery-gateway.api-url", DELIVERY_GATEWAY::baseUrl);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ShipmentManualCreateService shipmentManualCreateService;

    @Autowired
    DeliveryBackfillJob job;

    @BeforeEach
    void cleanDatabaseAndGateway() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        DELIVERY_GATEWAY.resetAll();
    }

    @AfterAll
    static void stopWireMock() {
        DELIVERY_GATEWAY.stop();
    }

    @Test
    void backfillsEnabledTenantShipmentEventsAndPersistsCursor() {
        TenantRegistrationResult tenant = registerTenant("backfill-a");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        createLocalShipment(tenant, "ship-backfill-1", "TRACK-BACKFILL-1");
        stubShipment("ship-backfill-1", "TRACK-BACKFILL-1", 200);
        stubEvents("ship-backfill-1", "TRACK-BACKFILL-1", 200);

        int processed = job.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(1);
        assertThat(countRows("claim_cases", tenant.tenantId())).isEqualTo(1);
        assertThat(cursor(tenant.tenantId())).isEqualTo("ship-backfill-1");
    }

    @Test
    void backfillFailureDoesNotAdvancePersistedCursor() {
        TenantRegistrationResult tenant = registerTenant("backfill-b");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        createLocalShipment(tenant, "ship-backfill-bad", "TRACK-BACKFILL-BAD");
        stubShipment("ship-backfill-bad", "TRACK-BACKFILL-BAD", 500);

        assertThatThrownBy(() -> job.runOnce()).isInstanceOf(RuntimeException.class);

        assertThat(countRows("shipment_events", tenant.tenantId())).isZero();
        assertThat(cursor(tenant.tenantId())).isNull();
    }

    private void stubShipment(String shipmentId, String trackingNumber, int status) {
        DELIVERY_GATEWAY.stubFor(get(urlEqualTo("/api/shipments/" + shipmentId))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody("""
                        {
                          "id":"%s","carrier":"dhl","trackingNumber":"%s",
                          "externalShipmentId":"%s","orderReference":"order-backfill",
                          "currentStatus":"returned","recipientSnapshot":{},
                          "deliveryAddressSnapshot":{},"metadata":{},
                          "lastEventAt":"2026-05-20T10:15:30Z"
                        }
                        """.formatted(shipmentId, trackingNumber, shipmentId))));
    }

    private void stubEvents(String shipmentId, String trackingNumber, int status) {
        DELIVERY_GATEWAY.stubFor(get(urlEqualTo("/api/shipments/" + shipmentId + "/events"))
                .willReturn(aResponse().withStatus(status).withHeader("Content-Type", "application/json").withBody("""
                        {"events":[{
                          "sourceEventId":"evt-%s","carrier":"dhl","trackingNumber":"%s",
                          "externalShipmentId":"%s","orderReference":"order-backfill",
                          "status":"returned","occurredAt":"2026-05-20T10:15:30Z",
                          "payload":{},"recipientSnapshot":{},"deliveryAddressSnapshot":{},
                          "metadata":{"source":"delivery-backfill"}
                        }]}
                        """.formatted(shipmentId, trackingNumber, shipmentId))));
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

    private void createLocalShipment(TenantRegistrationResult tenant, String externalId, String trackingNumber) {
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
        shipmentManualCreateService.create(context, new ShipmentManualCreateService.CreateShipmentCommand(
                "dhl", trackingNumber, externalId, "order-backfill", "registered", "{}", "{}", "{}"));
    }

    private int countRows(String table, UUID tenantId) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where tenant_id=?", Integer.class, tenantId);
    }

    private String cursor(UUID tenantId) {
        return jdbcTemplate.query("""
                select last_message_id from ingestion_cursors
                where tenant_id = ? and source_name = 'delivery-backfill'
                  and consumer_group = 'returns-claims-engine'
                """, (rs, rowNum) -> rs.getString("last_message_id"), tenantId)
                .stream().findFirst().orElse(null);
    }
}
