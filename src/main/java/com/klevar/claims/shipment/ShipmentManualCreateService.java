package com.klevar.claims.shipment;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.audit.AuditEvent;
import com.klevar.claims.common.audit.AuditWriter;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ShipmentManualCreateService {

    private static final Set<String> CARRIERS = Set.of("dhl", "dpd", "gls", "manual");
    private static final Set<String> STATUSES = Set.of("registered", "in_transit", "out_for_delivery",
            "delivered", "failed_attempt", "returned", "exception", "unknown");

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final AuditWriter auditWriter;

    public ShipmentManualCreateService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock,
            AuditWriter auditWriter) {
        if (jdbcTemplate == null || objectMapper == null || clock == null || auditWriter == null) {
            throw new IllegalArgumentException("jdbcTemplate, objectMapper, clock and auditWriter are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.auditWriter = auditWriter;
    }

    @Transactional
    public Shipment create(TenantContext tenantContext, CreateShipmentCommand command) {
        requireTenant(tenantContext);
        ShipmentValues values = ShipmentValues.from(command, objectMapper);
        Instant now = Instant.now(clock);
        try {
            UUID id = jdbcTemplate.queryForObject("""
                    insert into shipments (
                        tenant_id, external_shipment_id, tracking_number, carrier, order_reference,
                        current_status, recipient_snapshot, delivery_address_snapshot, metadata,
                        created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::jsonb, ?, ?)
                    returning id
                    """, UUID.class, tenantContext.tenantId(), values.externalShipmentId(),
                    values.trackingNumber(), values.carrier(), values.orderReference(), values.currentStatus(),
                    values.recipientSnapshot(), values.deliveryAddressSnapshot(), values.metadata(),
                    Timestamp.from(now), Timestamp.from(now));
            Shipment shipment = get(tenantContext, id);
            auditWriter.write(AuditEvent.record(tenantContext.tenantId(), AuditEvent.Actor.apiKey(tenantContext.slug()),
                    "shipment", shipment.id(), "shipment.created", Map.of(), auditState(shipment), clock));
            return shipment;
        } catch (DuplicateKeyException ex) {
            throw new TenantResourceConflictException("Shipment already exists for tenant");
        }
    }

    private Shipment get(TenantContext tenantContext, UUID id) {
        return jdbcTemplate.queryForObject("""
                select id, tenant_id, external_shipment_id, tracking_number, carrier, order_reference,
                       current_status, recipient_snapshot::text, delivery_address_snapshot::text, metadata::text,
                       last_event_at, created_at, updated_at
                from shipments
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> new Shipment(
                        rs.getObject("id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getString("external_shipment_id"),
                        rs.getString("tracking_number"),
                        rs.getString("carrier"),
                        rs.getString("order_reference"),
                        rs.getString("current_status"),
                        rs.getString("recipient_snapshot"),
                        rs.getString("delivery_address_snapshot"),
                        rs.getString("metadata"),
                        rs.getTimestamp("last_event_at") == null ? null : rs.getTimestamp("last_event_at").toInstant(),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(), id);
    }

    private static Map<String, Object> auditState(Shipment shipment) {
        return Map.ofEntries(
                Map.entry("trackingNumber", shipment.trackingNumber()),
                Map.entry("carrier", shipment.carrier()),
                Map.entry("currentStatus", shipment.currentStatus()),
                Map.entry("externalShipmentId", value(shipment.externalShipmentId())),
                Map.entry("orderReference", value(shipment.orderReference())));
    }

    private static Object value(Object value) {
        return value == null ? "" : value;
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record CreateShipmentCommand(String carrier, String trackingNumber, String externalShipmentId,
            String orderReference, String currentStatus, String recipientSnapshot,
            String deliveryAddressSnapshot, String metadata) {
    }

    public record Shipment(UUID id, UUID tenantId, String externalShipmentId, String trackingNumber,
            String carrier, String orderReference, String currentStatus, String recipientSnapshot,
            String deliveryAddressSnapshot, String metadata, Instant lastEventAt, Instant createdAt,
            Instant updatedAt) {
    }

    private record ShipmentValues(String carrier, String trackingNumber, String externalShipmentId,
            String orderReference, String currentStatus, String recipientSnapshot,
            String deliveryAddressSnapshot, String metadata) {

        static ShipmentValues from(CreateShipmentCommand command, ObjectMapper objectMapper) {
            if (command == null) {
                throw new IllegalArgumentException("command is required");
            }
            return new ShipmentValues(
                    normalize(command.carrier(), CARRIERS, "carrier"),
                    requireText(command.trackingNumber(), "trackingNumber"),
                    stripNullable(command.externalShipmentId()),
                    stripNullable(command.orderReference()),
                    normalizeStatus(command.currentStatus()),
                    json(command.recipientSnapshot(), objectMapper, "recipientSnapshot"),
                    json(command.deliveryAddressSnapshot(), objectMapper, "deliveryAddressSnapshot"),
                    json(command.metadata(), objectMapper, "metadata"));
        }
    }

    private static String normalize(String value, Set<String> allowed, String field) {
        String normalized = requireText(value, field).toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException(field + " is not supported");
        }
        return normalized;
    }

    private static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) {
            return "registered";
        }
        return normalize(value, STATUSES, "currentStatus");
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static String stripNullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String json(String value, ObjectMapper objectMapper, String field) {
        String resolved = value == null || value.isBlank() ? "{}" : value;
        try {
            objectMapper.readTree(resolved);
            return resolved;
        } catch (Exception ex) {
            throw new IllegalArgumentException(field + " must be valid JSON");
        }
    }
}
