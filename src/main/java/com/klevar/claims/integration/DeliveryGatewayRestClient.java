package com.klevar.claims.integration;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class DeliveryGatewayRestClient {

    private final RestClient restClient;

    @Autowired
    public DeliveryGatewayRestClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().deliveryGateway());
    }

    DeliveryGatewayRestClient(ClaimsRuntimeProperties.DeliveryGateway properties) {
        if (properties == null) {
            throw new IllegalArgumentException("delivery gateway properties are required");
        }
        RestClient.Builder builder = RestClient.builder().baseUrl(trimTrailingSlash(properties.apiUrl()));
        if (hasText(properties.apiKey())) {
            builder.defaultHeader("X-API-Key", properties.apiKey());
        }
        this.restClient = builder.build();
    }

    public ShipmentResponse getShipment(String shipmentId) {
        String id = requireShipmentId(shipmentId);
        return restClient.get()
                .uri("/api/shipments/{id}", id)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(ShipmentResponse.class);
    }

    public List<ShipmentEventResponse> getShipmentEvents(String shipmentId) {
        String id = requireShipmentId(shipmentId);
        ShipmentEventsResponse response = restClient.get()
                .uri("/api/shipments/{id}/events", id)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(ShipmentEventsResponse.class);
        return response == null || response.events() == null ? List.of() : response.events();
    }

    private String requireShipmentId(String shipmentId) {
        if (!hasText(shipmentId)) {
            throw new IllegalArgumentException("shipmentId is required");
        }
        return shipmentId.strip();
    }

    private static String trimTrailingSlash(String url) {
        if (!hasText(url)) {
            throw new IllegalArgumentException("delivery gateway apiUrl is required");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record ShipmentResponse(
            String id,
            String carrier,
            String trackingNumber,
            String externalShipmentId,
            String orderReference,
            String currentStatus,
            JsonNode recipientSnapshot,
            JsonNode deliveryAddressSnapshot,
            JsonNode metadata,
            Instant lastEventAt) {
    }

    public record ShipmentEventsResponse(List<ShipmentEventResponse> events) {
    }

    public record ShipmentEventResponse(
            String sourceEventId,
            String carrier,
            String trackingNumber,
            String externalShipmentId,
            String orderReference,
            String status,
            Instant occurredAt,
            JsonNode payload,
            JsonNode recipientSnapshot,
            JsonNode deliveryAddressSnapshot,
            JsonNode metadata) {
    }
}
