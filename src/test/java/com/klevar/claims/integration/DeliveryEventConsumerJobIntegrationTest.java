package com.klevar.claims.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.tenant.TenantRegistrationRequest;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantRegistrationService;

@Testcontainers
@SpringBootTest(properties = {
        "claims.environment=test",
        "claims.jobs.scheduling-enabled=false",
        "claims.self-registration-enabled=true",
        "claims.security.session-secret=placeholder-session-secret",
        "claims.security.api-key-pepper=placeholder-api-key-pepper",
        "claims.security.admin-bootstrap.email=admin@example.com",
        "claims.security.admin-bootstrap.password=placeholder-admin-password",
        "claims.tenant-defaults.timezone=Europe/London",
        "claims.tenant-defaults.currency=GBP",
        "claims.storage.local-path=./var/storage",
        "claims.integrations.delivery-gateway.enabled=true",
        "claims.integrations.delivery-gateway.stream=tracking:events",
        "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
        "claims.integrations.delivery-gateway.api-url=http://localhost:8081",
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
class DeliveryEventConsumerJobIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_consumer_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("spring.data.redis.url", DeliveryEventConsumerJobIntegrationTest::redisUrl);
        registry.add("claims.redis-url", DeliveryEventConsumerJobIntegrationTest::redisUrl);
        registry.add("claims.integrations.delivery-gateway.redis-url", DeliveryEventConsumerJobIntegrationTest::redisUrl);
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    DeliveryEventConsumerJob job;

    @Autowired
    @Qualifier("deliveryGatewayRedisTemplate")
    StringRedisTemplate redisTemplate;

    @BeforeEach
    void cleanDatabaseAndRedis() {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        redisTemplate.delete("tracking:events");
    }

    @Test
    void consumesEnabledTenantRedisEventAndAcknowledgesAfterCreatingClaimCase() {
        TenantRegistrationResult tenant = registerTenant("consumer-a");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        addTrackingEvent(tenant.tenantId(), "gateway-consumer-1", "exception");

        int processed = job.pollOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(1);
        assertThat(countRows("claim_cases", tenant.tenantId())).isEqualTo(1);
        assertThat(currentStatus(tenant.tenantId(), "TRACK-CONSUMER-1")).isEqualTo("exception");
        assertThat(job.pollOnce()).isZero();
    }

    @Test
    void duplicateRedisStreamMessagesWithSameSourceEventDoNotCreateDuplicateClaims() {
        TenantRegistrationResult tenant = registerTenant("consumer-duplicate-stream");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        addTrackingEvent(tenant.tenantId(), "gateway-duplicate-event", "exception");
        addTrackingEvent(tenant.tenantId(), "gateway-duplicate-event", "exception");

        int processed = job.pollOnce();

        assertThat(processed).isEqualTo(2);
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(1);
        assertThat(countRows("claim_cases", tenant.tenantId())).isEqualTo(1);
        assertThat(deliveryExceptionClaims(tenant.tenantId())).isEqualTo(1);
        assertThat(pendingMessageCount()).isZero();
        assertThat(job.pollOnce()).isZero();
    }

    @Test
    void consumesFiftyTrackingEventsWithinOneSecondForLocalThroughputTarget() {
        TenantRegistrationResult tenant = registerTenant("consumer-throughput");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        for (int index = 0; index < 50; index++) {
            addTrackingEvent(tenant.tenantId(), "throughput-event-" + index, "delivered",
                    "TRACK-THROUGHPUT-" + index);
        }

        long started = System.nanoTime();
        int processed = job.pollOnce();
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - started).toMillis();

        assertThat(processed).isEqualTo(50);
        assertThat(elapsedMillis).isLessThan(1_000L);
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(50);
        assertThat(countRows("claim_cases", tenant.tenantId())).isZero();
        assertThat(job.pollOnce()).isZero();
    }

    @Test
    void rejectsEventsWithoutTenantIdAndLeavesMessageUnacknowledgedForRetry() {
        TenantRegistrationResult tenant = registerTenant("consumer-b");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        redisTemplate.opsForStream().add("tracking:events", eventMap(null, "gateway-consumer-bad", "returned"));

        assertThatThrownBy(() -> job.pollOnce())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenantId");
        assertThat(countRows("shipment_events", tenant.tenantId())).isZero();
        assertThat(pendingMessageCount()).isEqualTo(1L);
    }

    @Test
    void doesNotAcknowledgeAnyBatchMessageWhenDatabaseWorkRollsBack() {
        TenantRegistrationResult tenant = registerTenant("consumer-c");
        enableIntegration(tenant.tenantId(), "delivery-gateway");
        addTrackingEvent(tenant.tenantId(), "gateway-consumer-good-before-bad", "exception");
        redisTemplate.opsForStream().add("tracking:events", eventMap(null, "gateway-consumer-bad-after-good", "returned"));

        assertThatThrownBy(() -> job.pollOnce())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenantId");

        assertThat(countRows("shipment_events", tenant.tenantId())).isZero();
        assertThat(countRows("claim_cases", tenant.tenantId())).isZero();
        assertThat(pendingMessageCount()).isEqualTo(2L);
    }

    @Test
    void retriesPendingMessageAfterPreviousPollFailureAndAcknowledgesAfterSuccess() {
        TenantRegistrationResult tenant = registerTenant("consumer-d");
        addTrackingEvent(tenant.tenantId(), "gateway-consumer-retry", "exception");

        assertThatThrownBy(() -> job.pollOnce())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("delivery gateway tenant is not enabled");
        assertThat(countRows("shipment_events", tenant.tenantId())).isZero();
        assertThat(pendingMessageCount()).isEqualTo(1L);

        enableIntegration(tenant.tenantId(), "delivery-gateway");

        int processed = job.pollOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(1);
        assertThat(countRows("claim_cases", tenant.tenantId())).isEqualTo(1);
        assertThat(pendingMessageCount()).isZero();
        assertThat(job.pollOnce()).isZero();
    }

    private void addTrackingEvent(UUID tenantId, String sourceEventId, String status) {
        addTrackingEvent(tenantId, sourceEventId, status, "TRACK-CONSUMER-1");
    }

    private void addTrackingEvent(UUID tenantId, String sourceEventId, String status, String trackingNumber) {
        redisTemplate.opsForStream().add("tracking:events", eventMap(tenantId, sourceEventId, status, trackingNumber));
    }

    private Map<String, String> eventMap(UUID tenantId, String sourceEventId, String status) {
        return eventMap(tenantId, sourceEventId, status, "TRACK-CONSUMER-1");
    }

    private Map<String, String> eventMap(UUID tenantId, String sourceEventId, String status, String trackingNumber) {
        java.util.LinkedHashMap<String, String> map = new java.util.LinkedHashMap<>();
        if (tenantId != null) {
            map.put("tenant_id", tenantId.toString());
        }
        map.put("source_event_id", sourceEventId);
        map.put("carrier", "dhl");
        map.put("tracking_number", trackingNumber);
        map.put("external_shipment_id", "ship-consumer-1");
        map.put("order_reference", "order-consumer-1");
        map.put("status", status);
        map.put("occurred_at", "2026-05-20T10:15:30Z");
        map.put("payload", "{\"carrierCode\":\"EXC\"}");
        map.put("recipient_snapshot", "{\"name\":\"Ada Recipient\"}");
        map.put("delivery_address_snapshot", "{\"city\":\"Berlin\"}");
        map.put("metadata", "{\"source\":\"delivery-gateway\"}");
        return map;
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

    private int countRows(String table, UUID tenantId) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where tenant_id=?", Integer.class, tenantId);
    }

    private String currentStatus(UUID tenantId, String trackingNumber) {
        return jdbcTemplate.queryForObject("select current_status from shipments where tenant_id=? and tracking_number=?",
                String.class, tenantId, trackingNumber);
    }

    private int deliveryExceptionClaims(UUID tenantId) {
        return jdbcTemplate.queryForObject("""
                select count(*) from claim_cases
                where tenant_id=? and case_type='delivery_exception'
                """, Integer.class, tenantId);
    }

    private long pendingMessageCount() {
        return redisTemplate.opsForStream().pending("tracking:events", "returns-claims-engine")
                .getTotalPendingMessages();
    }

    private static String redisUrl() {
        return "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379);
    }
}
