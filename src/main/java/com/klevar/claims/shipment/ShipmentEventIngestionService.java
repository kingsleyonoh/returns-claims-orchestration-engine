package com.klevar.claims.shipment;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.claim.ClaimAutoCaseService;
import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.idempotency.IdempotencyKey;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.observability.ObservabilityMetrics;

@Service
public class ShipmentEventIngestionService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AuditWriter auditWriter;
    private final ClaimAutoCaseService autoCaseService;
    private final ObservabilityMetrics metrics;

    public ShipmentEventIngestionService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock,
            AuditWriter auditWriter, ClaimAutoCaseService autoCaseService, ObservabilityMetrics metrics) {
        if (jdbcTemplate == null || objectMapper == null || clock == null || auditWriter == null
                || autoCaseService == null || metrics == null) {
            throw new IllegalArgumentException(
                    "jdbcTemplate, objectMapper, clock, auditWriter, autoCaseService and metrics are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.auditWriter = auditWriter;
        this.autoCaseService = autoCaseService;
        this.metrics = metrics;
    }

    @Transactional
    public ShipmentEventAppendResult upsertFromEvent(TenantContext tenantContext, UpsertShipmentEventCommand command) {
        requireTenant(tenantContext);
        EventValues values = EventValues.from(tenantContext, command, objectMapper);
        acquireDeduplicationLock(values.dedupKey());
        ShipmentEventAppendResult existing = findExistingEvent(tenantContext, values.dedupKey());
        if (existing != null) {
            metrics.recordTrackingEventDuplicate(values.carrier());
            return existing;
        }
        ShipmentAuditSnapshot beforeShipment = findShipmentForAudit(tenantContext, values.carrier(), values.trackingNumber());
        UUID shipmentId = upsertShipment(tenantContext, values);
        UUID eventId = insertEvent(tenantContext, shipmentId, values);
        if (eventId == null) {
            return findExistingEvent(tenantContext, values.dedupKey());
        }
        updateShipmentStatusFromInsertedEvent(tenantContext, shipmentId, values.status(), values.occurredAt());
        ShipmentAuditSnapshot afterShipment = findShipmentForAudit(tenantContext, shipmentId);
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "shipment", shipmentId, beforeShipment == null ? "shipment.created" : "shipment.updated",
                beforeShipment == null ? Map.of() : beforeShipment.auditState(), afterShipment.auditState(), clock));
        auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                "shipment_event", eventId, "shipment_event.appended", Map.of(), auditState(shipmentId, values), clock));
        autoCaseService.createOrUpdateForEvent(tenantContext,
                new ClaimAutoCaseService.AutoCaseCommand(shipmentId, values.trackingNumber(), values.status(), eventId,
                        values.sourceEventId()));
        metrics.recordTrackingEventIngested(values.carrier(), values.status());
        return new ShipmentEventAppendResult(shipmentId, eventId, values.dedupKey(), true);
    }

    private void acquireDeduplicationLock(String dedupKey) {
        jdbcTemplate.queryForList("select pg_advisory_xact_lock(hashtextextended(?, 0))", dedupKey);
    }

    private UUID upsertShipment(TenantContext tenantContext, EventValues values) {
        Instant now = Instant.now(clock);
        return jdbcTemplate.queryForObject("""
                insert into shipments (
                    tenant_id, external_shipment_id, tracking_number, carrier, order_reference,
                    current_status, recipient_snapshot, delivery_address_snapshot, metadata,
                    created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?)
                on conflict (tenant_id, carrier, tracking_number) do update set
                    external_shipment_id = coalesce(excluded.external_shipment_id, shipments.external_shipment_id),
                    order_reference = coalesce(excluded.order_reference, shipments.order_reference),
                    recipient_snapshot = case when excluded.recipient_snapshot = '{}'::jsonb
                        then shipments.recipient_snapshot else excluded.recipient_snapshot end,
                    delivery_address_snapshot = case when excluded.delivery_address_snapshot = '{}'::jsonb
                        then shipments.delivery_address_snapshot else excluded.delivery_address_snapshot end,
                    metadata = shipments.metadata || excluded.metadata,
                    updated_at = excluded.updated_at
                returning id
                """, UUID.class, tenantContext.tenantId(), values.externalShipmentId(), values.trackingNumber(),
                values.carrier(), values.orderReference(), values.status(), values.recipientSnapshot(),
                values.deliveryAddressSnapshot(), values.metadata(), Timestamp.from(now), Timestamp.from(now));
    }

    private UUID insertEvent(TenantContext tenantContext, UUID shipmentId, EventValues values) {
        Instant now = Instant.now(clock);
        List<UUID> eventIds = jdbcTemplate.queryForList("""
                insert into shipment_events (
                    tenant_id, shipment_id, source_event_id, carrier, status, occurred_at,
                    payload, dedup_key, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                on conflict (tenant_id, dedup_key) do nothing
                returning id
                """, UUID.class, tenantContext.tenantId(), shipmentId, values.sourceEventId(), values.carrier(),
                values.status(), Timestamp.from(values.occurredAt()), values.payload(), values.dedupKey(),
                Timestamp.from(now), Timestamp.from(now));
        return eventIds.isEmpty() ? null : eventIds.getFirst();
    }

    private void updateShipmentStatusFromInsertedEvent(
            TenantContext tenantContext, UUID shipmentId, String status, Instant occurredAt) {
        jdbcTemplate.update("""
                update shipments
                set current_status = ?, last_event_at = ?, updated_at = ?
                where tenant_id = ? and id = ? and (last_event_at is null or last_event_at <= ?)
                """, status, Timestamp.from(occurredAt), Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId(), shipmentId, Timestamp.from(occurredAt));
    }

    private ShipmentAuditSnapshot findShipmentForAudit(TenantContext tenantContext, String carrier, String trackingNumber) {
        return jdbcTemplate.query("""
                select id, carrier, tracking_number, current_status, external_shipment_id, order_reference, last_event_at
                from shipments
                where tenant_id = ? and carrier = ? and tracking_number = ?
                """, (rs, rowNum) -> new ShipmentAuditSnapshot(
                        rs.getObject("id", UUID.class),
                        rs.getString("carrier"),
                        rs.getString("tracking_number"),
                        rs.getString("current_status"),
                        rs.getString("external_shipment_id"),
                        rs.getString("order_reference"),
                        rs.getTimestamp("last_event_at") == null ? null : rs.getTimestamp("last_event_at").toInstant()),
                tenantContext.tenantId(), carrier, trackingNumber)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private ShipmentAuditSnapshot findShipmentForAudit(TenantContext tenantContext, UUID shipmentId) {
        return jdbcTemplate.queryForObject("""
                select id, carrier, tracking_number, current_status, external_shipment_id, order_reference, last_event_at
                from shipments
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> new ShipmentAuditSnapshot(
                        rs.getObject("id", UUID.class),
                        rs.getString("carrier"),
                        rs.getString("tracking_number"),
                        rs.getString("current_status"),
                        rs.getString("external_shipment_id"),
                        rs.getString("order_reference"),
                        rs.getTimestamp("last_event_at") == null ? null : rs.getTimestamp("last_event_at").toInstant()),
                tenantContext.tenantId(), shipmentId);
    }

    private ShipmentEventAppendResult findExistingEvent(TenantContext tenantContext, String dedupKey) {
        return jdbcTemplate.query("""
                select shipment_id, id, dedup_key
                from shipment_events
                where tenant_id = ? and dedup_key = ?
                """, (rs, rowNum) -> new ShipmentEventAppendResult(
                        rs.getObject("shipment_id", UUID.class),
                        rs.getObject("id", UUID.class),
                        rs.getString("dedup_key"),
                        false), tenantContext.tenantId(), dedupKey)
                .stream()
                .findFirst()
                .orElse(null);
    }

    private static Map<String, Object> auditState(UUID shipmentId, EventValues values) {
        return Map.ofEntries(
                Map.entry("shipmentId", shipmentId.toString()),
                Map.entry("carrier", values.carrier()),
                Map.entry("trackingNumber", values.trackingNumber()),
                Map.entry("status", values.status()),
                Map.entry("occurredAt", values.occurredAt()),
                Map.entry("dedupKey", values.dedupKey()));
    }

    private static Object value(Object value) {
        return value == null ? "" : value;
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record UpsertShipmentEventCommand(String carrier, String trackingNumber, String externalShipmentId,
            String orderReference, String sourceEventId, String status, Instant occurredAt, String payload,
            String recipientSnapshot, String deliveryAddressSnapshot, String metadata) {
    }

    public record ShipmentEventAppendResult(UUID shipmentId, UUID eventId, String dedupKey, boolean inserted) {
    }

    private record ShipmentAuditSnapshot(UUID id, String carrier, String trackingNumber, String currentStatus,
            String externalShipmentId, String orderReference, Instant lastEventAt) {
        Map<String, Object> auditState() {
            return Map.ofEntries(
                    Map.entry("carrier", carrier),
                    Map.entry("trackingNumber", trackingNumber),
                    Map.entry("currentStatus", currentStatus),
                    Map.entry("externalShipmentId", value(externalShipmentId)),
                    Map.entry("orderReference", value(orderReference)),
                    Map.entry("lastEventAt", value(lastEventAt)));
        }
    }

    private record EventValues(String carrier, String trackingNumber, String externalShipmentId, String orderReference,
            String sourceEventId, String status, Instant occurredAt, String payload, String recipientSnapshot,
            String deliveryAddressSnapshot, String metadata, String dedupKey) {

        static EventValues from(TenantContext tenantContext, UpsertShipmentEventCommand command,
                ObjectMapper objectMapper) {
            if (command == null) {
                throw new IllegalArgumentException("command is required");
            }
            String carrier = ShipmentFieldNormalizer.carrier(command.carrier());
            String tracking = ShipmentFieldNormalizer.requiredText(command.trackingNumber(), "trackingNumber");
            String status = ShipmentFieldNormalizer.status(command.status(), null);
            Instant occurredAt = ShipmentFieldNormalizer.requiredInstant(command.occurredAt(), "occurredAt");
            String sourceEventId = ShipmentFieldNormalizer.nullableText(command.sourceEventId());
            String sourceKey = sourceEventId == null
                    ? carrier + ":" + tracking + ":" + status + ":" + occurredAt
                    : sourceEventId;
            return new EventValues(carrier, tracking, ShipmentFieldNormalizer.nullableText(command.externalShipmentId()),
                    ShipmentFieldNormalizer.nullableText(command.orderReference()), sourceEventId, status, occurredAt,
                    ShipmentFieldNormalizer.json(command.payload(), objectMapper, "payload"),
                    ShipmentFieldNormalizer.json(command.recipientSnapshot(), objectMapper, "recipientSnapshot"),
                    ShipmentFieldNormalizer.json(command.deliveryAddressSnapshot(), objectMapper,
                            "deliveryAddressSnapshot"),
                    ShipmentFieldNormalizer.json(command.metadata(), objectMapper, "metadata"),
                    IdempotencyKey.of(tenantContext.tenantId(), "shipment-event", sourceKey).dedupKey());
        }
    }
}
