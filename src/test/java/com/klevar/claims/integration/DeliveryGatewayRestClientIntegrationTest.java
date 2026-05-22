package com.klevar.claims.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

class DeliveryGatewayRestClientIntegrationTest {

    private WireMockServer wireMock;

    @BeforeEach
    void startWireMock() {
        wireMock = new WireMockServer(0);
        wireMock.start();
    }

    @AfterEach
    void stopWireMock() {
        wireMock.stop();
    }

    @Test
    void fetchesShipmentAndEventsWithDeliveryGatewayApiKey() {
        wireMock.stubFor(get(urlEqualTo("/api/shipments/ship-123"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {
                          "id":"ship-123",
                          "carrier":"dhl",
                          "trackingNumber":"TRACK-REST-1",
                          "externalShipmentId":"ship-123",
                          "orderReference":"order-123",
                          "currentStatus":"exception",
                          "recipientSnapshot":{"name":"Ada Recipient"},
                          "deliveryAddressSnapshot":{"city":"Berlin"},
                          "metadata":{"source":"rest"},
                          "lastEventAt":"2026-05-20T10:15:30Z"
                        }
                        """)));
        wireMock.stubFor(get(urlEqualTo("/api/shipments/ship-123/events"))
                .willReturn(aResponse().withHeader("Content-Type", "application/json").withBody("""
                        {"events":[{
                          "sourceEventId":"evt-rest-1",
                          "carrier":"dhl",
                          "trackingNumber":"TRACK-REST-1",
                          "externalShipmentId":"ship-123",
                          "orderReference":"order-123",
                          "status":"exception",
                          "occurredAt":"2026-05-20T10:15:30Z",
                          "payload":{"carrierCode":"EXC"},
                          "recipientSnapshot":{"name":"Ada Recipient"},
                          "deliveryAddressSnapshot":{"city":"Berlin"},
                          "metadata":{"source":"rest"}
                        }]}
                        """)));
        DeliveryGatewayRestClient client = new DeliveryGatewayRestClient(properties(wireMock.baseUrl()));

        DeliveryGatewayRestClient.ShipmentResponse shipment = client.getShipment("ship-123");
        List<DeliveryGatewayRestClient.ShipmentEventResponse> events = client.getShipmentEvents("ship-123");

        assertThat(shipment.currentStatus()).isEqualTo("exception");
        assertThat(shipment.lastEventAt()).isEqualTo(Instant.parse("2026-05-20T10:15:30Z"));
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().sourceEventId()).isEqualTo("evt-rest-1");
        assertThat(events.getFirst().payload().get("carrierCode").asText()).isEqualTo("EXC");
        wireMock.verify(getRequestedFor(urlEqualTo("/api/shipments/ship-123"))
                .withHeader("X-API-Key", com.github.tomakehurst.wiremock.client.WireMock.equalTo("placeholder-delivery-gateway-key")));
        wireMock.verify(getRequestedFor(urlEqualTo("/api/shipments/ship-123/events"))
                .withHeader("X-API-Key", com.github.tomakehurst.wiremock.client.WireMock.equalTo("placeholder-delivery-gateway-key")));
    }

    @Test
    void rejectsBlankShipmentIdsBeforeCallingDeliveryGateway() {
        DeliveryGatewayRestClient client = new DeliveryGatewayRestClient(properties(wireMock.baseUrl()));

        assertThatThrownBy(() -> client.getShipment(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("shipmentId");
        assertThatThrownBy(() -> client.getShipmentEvents(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("shipmentId");
        wireMock.verify(0, getRequestedFor(urlEqualTo("/api/shipments/")));
    }

    private ClaimsRuntimeProperties.DeliveryGateway properties(String baseUrl) {
        return new ClaimsRuntimeProperties.DeliveryGateway(
                true,
                "redis://localhost:16379",
                "tracking:events",
                "returns-claims-engine",
                baseUrl,
                "placeholder-delivery-gateway-key");
    }
}
