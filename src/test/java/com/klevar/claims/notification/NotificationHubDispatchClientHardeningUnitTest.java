package com.klevar.claims.notification;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

class NotificationHubDispatchClientHardeningUnitTest {

    private WireMockServer wireMock;
    private final ObjectMapper objectMapper = new ObjectMapper();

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
    void failsClosedWhenDisabledBlocksRedirectsAndEnforcesReadTimeout() {
        NotificationHubEventEnvelope envelope = new NotificationHubEventEnvelope(
                "claim.created", "evt-1", objectMapper.createObjectNode());

        NotificationHubDispatchClient disabled = new NotificationHubDispatchClient(
                new ClaimsRuntimeProperties.NotificationHub(false, wireMock.baseUrl(), "key"));
        assertThatThrownBy(() -> disabled.dispatch(envelope))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        NotificationHubDispatchClient redirectClient = new NotificationHubDispatchClient(
                new ClaimsRuntimeProperties.NotificationHub(true, wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(10), Duration.ofSeconds(10));

        wireMock.stubFor(post(urlEqualTo("/api/events"))
                .willReturn(aResponse().withStatus(302).withHeader("Location", wireMock.baseUrl() + "/stolen")));
        assertThatThrownBy(() -> redirectClient.dispatch(envelope))
                .isInstanceOf(EcosystemHttpClientFactory.OutboundRedirectBlockedException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo("/stolen")));

        wireMock.resetAll();
        NotificationHubDispatchClient timeoutClient = new NotificationHubDispatchClient(
                new ClaimsRuntimeProperties.NotificationHub(true, wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(3), Duration.ofMillis(250));
        wireMock.stubFor(post(urlEqualTo("/api/events"))
                .willReturn(aResponse().withStatus(202).withFixedDelay(1500)));
        assertThatThrownBy(() -> timeoutClient.dispatch(envelope))
                .isInstanceOf(ResourceAccessException.class);
    }
}
