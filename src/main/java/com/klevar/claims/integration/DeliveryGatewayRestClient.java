package com.klevar.claims.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

@Service
public class DeliveryGatewayRestClient {

    private static final String API_KEY_HEADER = "X-API-Key";

    private final ClaimsRuntimeProperties.DeliveryGateway properties;
    private final RestClient restClient;

    @Autowired
    public DeliveryGatewayRestClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().deliveryGateway());
    }

    DeliveryGatewayRestClient(ClaimsRuntimeProperties.DeliveryGateway properties) {
        this(properties, EcosystemHttpClientFactory.DEFAULT_CONNECT_TIMEOUT,
                EcosystemHttpClientFactory.DEFAULT_READ_TIMEOUT);
    }

    DeliveryGatewayRestClient(ClaimsRuntimeProperties.DeliveryGateway properties,
            Duration connectTimeout, Duration readTimeout) {
        if (properties == null) {
            throw new IllegalArgumentException("delivery gateway properties are required");
        }
        this.properties = properties;
        this.restClient = EcosystemHttpClientFactory.build(
                properties.apiUrl(), API_KEY_HEADER, properties.apiKey(), connectTimeout, readTimeout);
    }

    public ShipmentResponse getShipment(String shipmentId) {
        requireEnabled();
        String id = requireShipmentId(shipmentId);
        return restClient.get()
                .uri("/api/shipments/{id}", id)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(ShipmentResponse.class);
    }

    public List<ShipmentEventResponse> getShipmentEvents(String shipmentId) {
        requireEnabled();
        String id = requireShipmentId(shipmentId);
        ShipmentEventsResponse response = restClient.get()
                .uri("/api/shipments/{id}/events", id)
                .header(HttpHeaders.ACCEPT, "application/json")
                .retrieve()
                .body(ShipmentEventsResponse.class);
        return response == null || response.events() == null ? List.of() : response.events();
    }

    private void requireEnabled() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            throw new IllegalStateException("delivery gateway integration is disabled");
        }
    }

    private String requireShipmentId(String shipmentId) {
        if (!hasText(shipmentId)) {
            throw new IllegalArgumentException("shipmentId is required");
        }
        return shipmentId.strip();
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
