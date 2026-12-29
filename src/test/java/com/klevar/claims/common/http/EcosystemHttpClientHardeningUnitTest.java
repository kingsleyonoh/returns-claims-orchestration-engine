package com.klevar.claims.common.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

class EcosystemHttpClientHardeningUnitTest {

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
    void blocksHttpRedirectsWithoutFollowingOrForwardingApiKey() {
        wireMock.stubFor(get(urlEqualTo("/api/start"))
                .willReturn(aResponse()
                        .withStatus(302)
                        .withHeader("Location", wireMock.baseUrl() + "/api/leaked-target")));
        wireMock.stubFor(get(urlEqualTo("/api/leaked-target"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));

        RestClient client = EcosystemHttpClientFactory.build(
                wireMock.baseUrl(), "secret-api-key", Duration.ofSeconds(10), Duration.ofSeconds(10));

        assertThatThrownBy(() -> client.get().uri("/api/start").retrieve().toBodilessEntity())
                .isInstanceOf(EcosystemHttpClientFactory.OutboundRedirectBlockedException.class)
                .hasMessageContaining("redirects are disabled");

        wireMock.verify(0, getRequestedFor(urlEqualTo("/api/leaked-target")));
    }

    @Test
    void enforcesConfiguredReadTimeout() {
        wireMock.stubFor(get(urlEqualTo("/api/slow"))
                .willReturn(aResponse().withStatus(200).withFixedDelay(1500).withBody("late")));

        RestClient client = EcosystemHttpClientFactory.build(
                wireMock.baseUrl(), "secret-api-key", Duration.ofSeconds(3), Duration.ofMillis(250));

        Instant started = Instant.now();
        assertThatThrownBy(() -> client.get().uri("/api/slow").retrieve().body(String.class))
                .isInstanceOf(ResourceAccessException.class);
        assertThat(Duration.between(started, Instant.now())).isLessThan(Duration.ofMillis(1200));
    }

    @Test
    void rejectsUnsupportedSchemesAndNonPositiveTimeouts() {
        assertThatThrownBy(() -> EcosystemHttpClientFactory.build("ftp://example.com", "k"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EcosystemHttpClientFactory.build("http://example.com", "k", Duration.ZERO, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EcosystemHttpClientFactory.build("http://example.com", "k", Duration.ofSeconds(1), Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
