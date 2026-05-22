package com.klevar.claims.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Testcontainers
class DeliveryGatewayRedisStreamClientIntegrationTest {

    private static final String STREAM = "tracking:events";
    private static final String GROUP = "returns-claims-engine";

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    private LettuceConnectionFactory connectionFactory;
    private StringRedisTemplate redisTemplate;
    private DeliveryGatewayRedisStreamClient client;

    @BeforeEach
    void setUp() {
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(
                REDIS.getHost(), REDIS.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        redisTemplate = new StringRedisTemplate(connectionFactory);
        redisTemplate.delete(STREAM);
        client = new DeliveryGatewayRedisStreamClient(redisTemplate, deliveryGatewayProperties());
    }

    @AfterEach
    void tearDown() {
        if (connectionFactory != null) {
            connectionFactory.destroy();
        }
    }

    @Test
    void readsTrackingEventsFromConfiguredDeliveryGatewayStreamAndAcknowledgesThem() {
        client.ensureConsumerGroup();
        RecordId recordId = addTrackingEvent("gateway-event-1", "exception");

        List<DeliveryGatewayTrackingEvent> events = client.readNewEvents("consumer-a", 10, Duration.ofMillis(50));

        assertThat(events).hasSize(1);
        DeliveryGatewayTrackingEvent event = events.getFirst();
        assertThat(event.messageId()).isEqualTo(recordId.getValue());
        assertThat(event.sourceEventId()).isEqualTo("gateway-event-1");
        assertThat(event.carrier()).isEqualTo("dhl");
        assertThat(event.trackingNumber()).isEqualTo("TRACK-REDIS-1");
        assertThat(event.externalShipmentId()).isEqualTo("ship-1");
        assertThat(event.orderReference()).isEqualTo("order-1");
        assertThat(event.status()).isEqualTo("exception");
        assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-05-20T10:15:30Z"));
        assertThat(event.payload()).contains("carrierCode");

        assertThat(client.acknowledge(event.messageId())).isEqualTo(1L);
        assertThat(client.readNewEvents("consumer-a", 10, Duration.ofMillis(10))).isEmpty();
    }

    @Test
    void ensureConsumerGroupIsIdempotentWhenGroupAlreadyExists() {
        client.ensureConsumerGroup();
        client.ensureConsumerGroup();
        addTrackingEvent("gateway-event-2", "returned");

        List<DeliveryGatewayTrackingEvent> events = client.readNewEvents("consumer-b", 1, Duration.ofMillis(50));

        assertThat(events).extracting(DeliveryGatewayTrackingEvent::status).containsExactly("returned");
    }

    @Test
    void rejectsMalformedTrackingEventsWithoutAcknowledgingTheMessage() {
        client.ensureConsumerGroup();
        RecordId recordId = addTrackingEvent("gateway-event-bad", "lost");

        assertThatThrownBy(() -> client.readNewEvents("consumer-bad", 1, Duration.ofMillis(50)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("status");

        assertThat(client.acknowledge(recordId.getValue())).isEqualTo(1L);
    }

    @Test
    void rejectsInvalidReadRequestsBeforeTouchingRedis() {
        assertThatThrownBy(() -> client.readNewEvents(" ", 1, Duration.ofMillis(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("consumerName");
        assertThatThrownBy(() -> client.readNewEvents("consumer", 0, Duration.ofMillis(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("count");
    }

    private RecordId addTrackingEvent(String sourceEventId, String status) {
        return redisTemplate.opsForStream().add(STREAM, Map.ofEntries(
                Map.entry("source_event_id", sourceEventId),
                Map.entry("carrier", "dhl"),
                Map.entry("tracking_number", "TRACK-REDIS-1"),
                Map.entry("external_shipment_id", "ship-1"),
                Map.entry("order_reference", "order-1"),
                Map.entry("status", status),
                Map.entry("occurred_at", "2026-05-20T10:15:30Z"),
                Map.entry("payload", "{\"carrierCode\":\"EXC\"}"),
                Map.entry("recipient_snapshot", "{\"name\":\"Ada Recipient\"}"),
                Map.entry("delivery_address_snapshot", "{\"city\":\"Berlin\"}"),
                Map.entry("metadata", "{\"source\":\"delivery-gateway\"}")));
    }

    private ClaimsRuntimeProperties.DeliveryGateway deliveryGatewayProperties() {
        return new ClaimsRuntimeProperties.DeliveryGateway(
                true,
                "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379),
                STREAM,
                GROUP,
                "http://localhost:8081",
                "placeholder-delivery-gateway-key");
    }
}
