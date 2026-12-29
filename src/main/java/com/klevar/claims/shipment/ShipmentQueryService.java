package com.klevar.claims.shipment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ShipmentQueryService {

    static final int DEFAULT_LIST_LIMIT = 500;

    private final JdbcTemplate jdbcTemplate;

    public ShipmentQueryService(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ShipmentSummary> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select id, external_shipment_id, tracking_number, carrier, order_reference,
                       current_status, recipient_snapshot::text, delivery_address_snapshot::text, metadata::text,
                       last_event_at, created_at, updated_at
                from shipments
                where tenant_id = ?
                order by updated_at desc, created_at desc
                limit ?
                """, (rs, rowNum) -> new ShipmentSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("external_shipment_id"),
                        rs.getString("tracking_number"),
                        rs.getString("carrier"),
                        rs.getString("order_reference"),
                        rs.getString("current_status"),
                        rs.getString("recipient_snapshot"),
                        rs.getString("delivery_address_snapshot"),
                        rs.getString("metadata"),
                        timestamp(rs.getTimestamp("last_event_at")),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()), tenantContext.tenantId(), DEFAULT_LIST_LIMIT);
    }

    public List<ShipmentEventSummary> listEvents(TenantContext tenantContext, UUID shipmentId) {
        get(tenantContext, shipmentId);
        return jdbcTemplate.query("""
                select id, shipment_id, source_event_id, carrier, status, occurred_at, payload::text,
                       dedup_key, created_at, updated_at
                from shipment_events
                where tenant_id = ? and shipment_id = ?
                order by occurred_at desc, created_at desc
                limit ?
                """, (rs, rowNum) -> new ShipmentEventSummary(
                        rs.getObject("id", UUID.class),
                        rs.getObject("shipment_id", UUID.class),
                        rs.getString("source_event_id"),
                        rs.getString("carrier"),
                        rs.getString("status"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("payload"),
                        rs.getString("dedup_key"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(), shipmentId, DEFAULT_LIST_LIMIT);
    }

    public ShipmentEventSummary getEvent(TenantContext tenantContext, UUID shipmentId, UUID eventId) {
        requireTenant(tenantContext);
        if (shipmentId == null || eventId == null) {
            throw new IllegalArgumentException("shipmentId and eventId are required");
        }
        return jdbcTemplate.query("""
                select id, shipment_id, source_event_id, carrier, status, occurred_at, payload::text,
                       dedup_key, created_at, updated_at
                from shipment_events
                where tenant_id = ? and shipment_id = ? and id = ?
                """, (rs, rowNum) -> new ShipmentEventSummary(
                        rs.getObject("id", UUID.class),
                        rs.getObject("shipment_id", UUID.class),
                        rs.getString("source_event_id"),
                        rs.getString("carrier"),
                        rs.getString("status"),
                        rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("payload"),
                        rs.getString("dedup_key"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(), shipmentId, eventId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Shipment event was not found for tenant"));
    }

    public java.util.Optional<ShipmentSummary> findByCarrierAndTracking(
            TenantContext tenantContext, String carrier, String trackingNumber) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select id, external_shipment_id, tracking_number, carrier, order_reference,
                       current_status, recipient_snapshot::text, delivery_address_snapshot::text, metadata::text,
                       last_event_at, created_at, updated_at
                from shipments
                where tenant_id = ? and carrier = ? and tracking_number = ?
                """, (rs, rowNum) -> new ShipmentSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("external_shipment_id"),
                        rs.getString("tracking_number"),
                        rs.getString("carrier"),
                        rs.getString("order_reference"),
                        rs.getString("current_status"),
                        rs.getString("recipient_snapshot"),
                        rs.getString("delivery_address_snapshot"),
                        rs.getString("metadata"),
                        timestamp(rs.getTimestamp("last_event_at")),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()), tenantContext.tenantId(), carrier, trackingNumber)
                .stream()
                .findFirst();
    }

    public ShipmentSummary get(TenantContext tenantContext, UUID id) {
        requireTenant(tenantContext);
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        return jdbcTemplate.query("""
                select id, external_shipment_id, tracking_number, carrier, order_reference,
                       current_status, recipient_snapshot::text, delivery_address_snapshot::text, metadata::text,
                       last_event_at, created_at, updated_at
                from shipments
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> new ShipmentSummary(
                        rs.getObject("id", UUID.class),
                        rs.getString("external_shipment_id"),
                        rs.getString("tracking_number"),
                        rs.getString("carrier"),
                        rs.getString("order_reference"),
                        rs.getString("current_status"),
                        rs.getString("recipient_snapshot"),
                        rs.getString("delivery_address_snapshot"),
                        rs.getString("metadata"),
                        timestamp(rs.getTimestamp("last_event_at")),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()), tenantContext.tenantId(), id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Shipment was not found for tenant"));
    }

    private static Instant timestamp(java.sql.Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record ShipmentSummary(UUID id, String externalShipmentId, String trackingNumber, String carrier,
            String orderReference, String currentStatus, String recipientSnapshot, String deliveryAddressSnapshot,
            String metadata, Instant lastEventAt, Instant createdAt, Instant updatedAt) {
    }

    public record ShipmentEventSummary(UUID id, UUID shipmentId, String sourceEventId, String carrier, String status,
            Instant occurredAt, String payload, String dedupKey, Instant createdAt, Instant updatedAt) {
    }
}
