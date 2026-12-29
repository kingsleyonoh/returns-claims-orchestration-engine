package com.klevar.claims.integration;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class DeliveryGatewayRedisStreamClient {

    private final StringRedisTemplate redisTemplate;
    private final ClaimsRuntimeProperties.DeliveryGateway properties;

    @Autowired
    public DeliveryGatewayRedisStreamClient(
            @Qualifier("deliveryGatewayRedisTemplate") StringRedisTemplate redisTemplate,
            ClaimsRuntimeProperties runtimeProperties) {
        this(redisTemplate, runtimeProperties.integrations().deliveryGateway());
    }

    DeliveryGatewayRedisStreamClient(StringRedisTemplate redisTemplate,
            ClaimsRuntimeProperties.DeliveryGateway properties) {
        if (redisTemplate == null || properties == null) {
            throw new IllegalArgumentException("redisTemplate and delivery gateway properties are required");
        }
        this.redisTemplate = redisTemplate;
        this.properties = properties;
    }

    public void ensureConsumerGroup() {
        requireEnabled();
        try {
            redisTemplate.execute((RedisCallback<Void>) connection -> {
                connection.streamCommands().xGroupCreate(streamBytes(), properties.consumerGroup(),
                        ReadOffset.from("0-0"), true);
                return null;
            });
        } catch (RedisSystemException ex) {
            if (!isBusyGroup(ex)) {
                throw ex;
            }
        }
    }

    public List<DeliveryGatewayTrackingEvent> readPendingEvents(String consumerName, int count, Duration minIdle) {
        requireEnabled();
        String consumer = DeliveryGatewayTrackingStatus.requireText(consumerName, "consumerName");
        requirePositiveCount(count);
        Duration idleFor = minIdle == null ? Duration.ZERO : minIdle;
        Range<String> allMessageIds = Range.unbounded();
        var pending = redisTemplate.opsForStream().pending(
                properties.stream(), properties.consumerGroup(), allMessageIds, count);
        if (pending == null || pending.isEmpty()) {
            return List.of();
        }
        List<RecordId> ids = new ArrayList<>();
        for (var message : pending) {
            if (message.getElapsedTimeSinceLastDelivery().compareTo(idleFor) >= 0) {
                ids.add(message.getId());
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().claim(
                properties.stream(), properties.consumerGroup(), consumer, idleFor, ids.toArray(RecordId[]::new));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        return records.stream().map(this::mapRecord).toList();
    }

    @SuppressWarnings("unchecked")
    public List<DeliveryGatewayTrackingEvent> readNewEvents(String consumerName, int count, Duration block) {
        requireEnabled();
        String consumer = DeliveryGatewayTrackingStatus.requireText(consumerName, "consumerName");
        requirePositiveCount(count);
        Duration blockFor = block == null ? Duration.ZERO : block;
        StreamReadOptions options = StreamReadOptions.empty().count(count).block(blockFor);
        List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                Consumer.from(properties.consumerGroup(), consumer),
                options,
                StreamOffset.create(properties.stream(), ReadOffset.lastConsumed()));
        if (records == null || records.isEmpty()) {
            return List.of();
        }
        return records.stream().map(this::mapRecord).toList();
    }

    public long acknowledge(String messageId) {
        requireEnabled();
        String id = DeliveryGatewayTrackingStatus.requireText(messageId, "messageId");
        return acknowledgeAll(List.of(id));
    }

    public long acknowledgeAll(List<String> messageIds) {
        requireEnabled();
        if (messageIds == null || messageIds.isEmpty()) {
            return 0L;
        }
        String[] ids = messageIds.stream()
                .map(id -> DeliveryGatewayTrackingStatus.requireText(id, "messageId"))
                .toArray(String[]::new);
        Long acknowledged = redisTemplate.opsForStream().acknowledge(
                properties.stream(), properties.consumerGroup(), ids);
        return acknowledged == null ? 0L : acknowledged;
    }

    private void requireEnabled() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            throw new IllegalStateException("delivery gateway integration is disabled");
        }
    }

    private void requirePositiveCount(int count) {
        if (count < 1) {
            throw new IllegalArgumentException("count must be greater than zero");
        }
    }

    private DeliveryGatewayTrackingEvent mapRecord(MapRecord<String, Object, Object> record) {
        Map<Object, Object> values = record.getValue();
        return new DeliveryGatewayTrackingEvent(
                record.getId().getValue(),
                DeliveryGatewayTrackingStatus.nullableText(text(values, "tenant_id", "tenantId")),
                text(values, "source_event_id", "sourceEventId"),
                DeliveryGatewayTrackingStatus.requireText(text(values, "carrier"), "carrier").toLowerCase(),
                DeliveryGatewayTrackingStatus.requireText(
                        text(values, "tracking_number", "trackingNumber"), "trackingNumber"),
                DeliveryGatewayTrackingStatus.nullableText(text(values, "external_shipment_id", "externalShipmentId")),
                DeliveryGatewayTrackingStatus.nullableText(text(values, "order_reference", "orderReference")),
                DeliveryGatewayTrackingStatus.requireSupported(text(values, "status")),
                occurredAt(values),
                jsonOrEmpty(values, "payload"),
                jsonOrEmpty(values, "recipient_snapshot", "recipientSnapshot"),
                jsonOrEmpty(values, "delivery_address_snapshot", "deliveryAddressSnapshot"),
                jsonOrEmpty(values, "metadata"));
    }

    private Instant occurredAt(Map<Object, Object> values) {
        String value = DeliveryGatewayTrackingStatus.requireText(
                text(values, "occurred_at", "occurredAt"), "occurredAt");
        try {
            return Instant.parse(value);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("occurredAt must be an ISO-8601 instant", ex);
        }
    }

    private String jsonOrEmpty(Map<Object, Object> values, String... keys) {
        String value = text(values, keys);
        return DeliveryGatewayTrackingStatus.nullableText(value) == null ? "{}" : value.trim();
    }

    private String text(Map<Object, Object> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }

    private byte[] streamBytes() {
        return properties.stream().getBytes(StandardCharsets.UTF_8);
    }

    private boolean isBusyGroup(DataAccessException ex) {
        Throwable current = ex;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }
}
