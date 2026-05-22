package com.klevar.claims.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.extension.RegisterExtension;

class WireMockConnectorInfrastructureTest {

    @RegisterExtension
    static WireMockExtension optionalConnector = WireMockExtension.newInstance().build();

    @Test
    void wireMockStubsOptionalConnectorSuccessResponses() throws Exception {
        optionalConnector.stubFor(get(urlEqualTo("/api/shipments/demo-shipment"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"demo-shipment\",\"status\":\"returned\"}")));

        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(optionalConnector.baseUrl() + "/api/shipments/demo-shipment")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("demo-shipment", "returned");
    }

    @Test
    void wireMockStubsOptionalConnectorFailureResponses() throws Exception {
        optionalConnector.stubFor(get(urlEqualTo("/api/shipments/downstream-error"))
                .willReturn(aResponse().withStatus(503).withBody("delivery gateway unavailable")));

        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(optionalConnector.baseUrl() + "/api/shipments/downstream-error")).GET().build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("delivery gateway unavailable");
    }
}
