package com.klevar.claims.shipment;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
@RequestMapping("/api/shipments")
public class ShipmentApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final ShipmentManualCreateService manualCreateService;
    private final ShipmentEventIngestionService eventIngestionService;
    private final ShipmentQueryService queryService;
    private final ObjectMapper objectMapper;

    public ShipmentApiController(ApiTenantContextResolver tenantContextResolver,
            ShipmentManualCreateService manualCreateService, ShipmentEventIngestionService eventIngestionService,
            ShipmentQueryService queryService, ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.manualCreateService = manualCreateService;
        this.eventIngestionService = eventIngestionService;
        this.queryService = queryService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public ShipmentsResponse list(HttpServletRequest request) {
        List<ShipmentResponse> shipments = queryService.list(tenantContextResolver.currentTenant(request))
                .stream()
                .map(this::toResponse)
                .toList();
        return new ShipmentsResponse(shipments);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ShipmentResponse create(@Valid @RequestBody CreateShipmentApiRequest body, HttpServletRequest request) {
        ShipmentManualCreateService.Shipment shipment = manualCreateService.create(
                tenantContextResolver.currentTenant(request),
                new ShipmentManualCreateService.CreateShipmentCommand(
                        body.carrier(), body.trackingNumber(), body.externalShipmentId(), body.orderReference(),
                        body.currentStatus(), json(body.recipientSnapshot()), json(body.deliveryAddressSnapshot()),
                        json(body.metadata())));
        return toResponse(shipment);
    }

    @GetMapping("/{id}")
    public ShipmentResponse get(@PathVariable UUID id, HttpServletRequest request) {
        return toResponse(queryService.get(tenantContextResolver.currentTenant(request), id));
    }

    @GetMapping("/{id}/events")
    public ShipmentEventsResponse events(@PathVariable UUID id, HttpServletRequest request) {
        List<ShipmentEventResponse> events = queryService.listEvents(tenantContextResolver.currentTenant(request), id)
                .stream()
                .map(this::toResponse)
                .toList();
        return new ShipmentEventsResponse(events);
    }

    @PostMapping("/{id}/events")
    @ResponseStatus(HttpStatus.CREATED)
    public ShipmentEventAppendResponse appendEvent(@PathVariable UUID id,
            @Valid @RequestBody AppendShipmentEventApiRequest body, HttpServletRequest request) {
        var tenantContext = tenantContextResolver.currentTenant(request);
        ShipmentQueryService.ShipmentSummary shipment = queryService.get(tenantContext, id);
        ShipmentEventIngestionService.ShipmentEventAppendResult result = eventIngestionService.upsertFromEvent(
                tenantContext,
                new ShipmentEventIngestionService.UpsertShipmentEventCommand(shipment.carrier(),
                        shipment.trackingNumber(), shipment.externalShipmentId(), shipment.orderReference(),
                        body.sourceEventId(), body.status(), body.occurredAt(), json(body.payload()),
                        shipment.recipientSnapshot(), shipment.deliveryAddressSnapshot(), json(body.metadata())));
        ShipmentQueryService.ShipmentEventSummary event = queryService.listEvents(tenantContext, result.shipmentId())
                .stream()
                .filter(candidate -> candidate.id().equals(result.eventId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("shipment event was not persisted"));
        ShipmentEventResponse response = toResponse(event);
        return new ShipmentEventAppendResponse(result.inserted(), response.id(), response.status(), response);
    }

    private ShipmentResponse toResponse(ShipmentManualCreateService.Shipment shipment) {
        return new ShipmentResponse(shipment.id(), shipment.externalShipmentId(), shipment.trackingNumber(),
                shipment.carrier(), shipment.orderReference(), shipment.currentStatus(),
                readJson(shipment.recipientSnapshot()), readJson(shipment.deliveryAddressSnapshot()),
                readJson(shipment.metadata()), shipment.lastEventAt(), shipment.createdAt(), shipment.updatedAt());
    }

    private ShipmentResponse toResponse(ShipmentQueryService.ShipmentSummary shipment) {
        return new ShipmentResponse(shipment.id(), shipment.externalShipmentId(), shipment.trackingNumber(),
                shipment.carrier(), shipment.orderReference(), shipment.currentStatus(),
                readJson(shipment.recipientSnapshot()), readJson(shipment.deliveryAddressSnapshot()),
                readJson(shipment.metadata()), shipment.lastEventAt(), shipment.createdAt(), shipment.updatedAt());
    }

    private ShipmentEventResponse toResponse(ShipmentQueryService.ShipmentEventSummary event) {
        return new ShipmentEventResponse(event.id(), event.shipmentId(), event.sourceEventId(), event.carrier(),
                event.status(), event.occurredAt(), readJson(event.payload()), event.dedupKey(), event.createdAt(),
                event.updatedAt());
    }

    private String json(JsonNode node) {
        return node == null || node.isNull() ? "{}" : node.toString();
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored shipment JSON is invalid");
        }
    }

    public record ShipmentsResponse(List<ShipmentResponse> shipments) {
    }

    public record ShipmentEventsResponse(List<ShipmentEventResponse> events) {
    }

    public record CreateShipmentApiRequest(
            @NotBlank @Pattern(regexp = "(?i)dhl|dpd|gls|manual") String carrier,
            @NotBlank @Size(max = 200) String trackingNumber,
            @Size(max = 200) String externalShipmentId,
            @Size(max = 200) String orderReference,
            @Pattern(regexp = "(?i)registered|in_transit|out_for_delivery|delivered|failed_attempt|returned|exception|unknown")
            String currentStatus,
            JsonNode recipientSnapshot,
            JsonNode deliveryAddressSnapshot,
            JsonNode metadata) {
    }

    public record AppendShipmentEventApiRequest(
            @Size(max = 200) String sourceEventId,
            @NotBlank @Pattern(regexp = "(?i)registered|in_transit|out_for_delivery|delivered|failed_attempt|returned|exception|unknown") String status,
            @NotNull Instant occurredAt,
            JsonNode payload,
            JsonNode metadata) {
    }

    public record ShipmentEventAppendResponse(boolean inserted, UUID id, String status, ShipmentEventResponse event) {
    }

    public record ShipmentEventResponse(UUID id, UUID shipmentId, String sourceEventId, String carrier, String status,
            Instant occurredAt, JsonNode payload, String dedupKey, Instant createdAt, Instant updatedAt) {
    }

    public record ShipmentResponse(UUID id, String externalShipmentId, String trackingNumber, String carrier,
            String orderReference, String currentStatus, JsonNode recipientSnapshot, JsonNode deliveryAddressSnapshot,
            JsonNode metadata, java.time.Instant lastEventAt, java.time.Instant createdAt,
            java.time.Instant updatedAt) {
    }
}
