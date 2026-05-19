package com.klevar.claims.shipment;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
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
    private final ShipmentQueryService queryService;
    private final ObjectMapper objectMapper;

    public ShipmentApiController(ApiTenantContextResolver tenantContextResolver,
            ShipmentManualCreateService manualCreateService, ShipmentQueryService queryService,
            ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.manualCreateService = manualCreateService;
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

    public record ShipmentResponse(UUID id, String externalShipmentId, String trackingNumber, String carrier,
            String orderReference, String currentStatus, JsonNode recipientSnapshot, JsonNode deliveryAddressSnapshot,
            JsonNode metadata, java.time.Instant lastEventAt, java.time.Instant createdAt,
            java.time.Instant updatedAt) {
    }
}
