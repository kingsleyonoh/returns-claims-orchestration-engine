package com.klevar.claims.integration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Duration;
import java.util.Map;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.client.ResourceAccessException;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

class IntegrationClientsHardeningUnitTest {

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
    void deliveryGatewayRestClientFailsClosedWhenDisabledBlocksRedirectsAndEnforcesTimeouts() {
        DeliveryGatewayRestClient disabled = new DeliveryGatewayRestClient(
                new ClaimsRuntimeProperties.DeliveryGateway(
                        false, "redis://localhost:16379", "tracking:events", "group", wireMock.baseUrl(), "key"));
        assertThatThrownBy(() -> disabled.getShipment("ship-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");
        assertThatThrownBy(() -> disabled.getShipmentEvents("ship-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        wireMock.stubFor(get(urlEqualTo("/api/shipments/ship-redirect"))
                .willReturn(aResponse().withStatus(302).withHeader("Location", wireMock.baseUrl() + "/stolen")));
        wireMock.stubFor(get(urlEqualTo("/api/shipments/ship-slow"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withFixedDelay(1500).withBody("{}")));

        DeliveryGatewayRestClient redirectClient = new DeliveryGatewayRestClient(
                new ClaimsRuntimeProperties.DeliveryGateway(
                        true, "redis://localhost:16379", "tracking:events", "group", wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(10), Duration.ofSeconds(10));
        DeliveryGatewayRestClient timeoutClient = new DeliveryGatewayRestClient(
                new ClaimsRuntimeProperties.DeliveryGateway(
                        true, "redis://localhost:16379", "tracking:events", "group", wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(5), Duration.ofMillis(250));

        assertThatThrownBy(() -> redirectClient.getShipment("ship-redirect"))
                .isInstanceOf(EcosystemHttpClientFactory.OutboundRedirectBlockedException.class);
        wireMock.verify(0, getRequestedFor(urlEqualTo("/stolen")));

        assertThatThrownBy(() -> timeoutClient.getShipment("ship-slow"))
                .isInstanceOf(ResourceAccessException.class);
    }

    @Test
    void disputeWorkbenchClientFailsClosedWhenDisabledBlocksRedirectsAndEnforcesTimeouts() {
        DisputeWorkbenchClient disabled = new DisputeWorkbenchClient(
                new ClaimsRuntimeProperties.DisputeWorkbench(false, wireMock.baseUrl(), "key"));
        assertThatThrownBy(() -> disabled.createException(Map.of("claim_id", "1")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        wireMock.stubFor(post(urlEqualTo("/api/exceptions"))
                .willReturn(aResponse().withStatus(307).withHeader("Location", wireMock.baseUrl() + "/stolen")));
        DisputeWorkbenchClient redirectClient = new DisputeWorkbenchClient(
                new ClaimsRuntimeProperties.DisputeWorkbench(true, wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(10), Duration.ofSeconds(10));

        assertThatThrownBy(() -> redirectClient.createException(Map.of("claim_id", "1")))
                .isInstanceOf(DisputeWorkbenchException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo("/stolen")));

        wireMock.resetAll();
        DisputeWorkbenchClient timeoutClient = new DisputeWorkbenchClient(
                new ClaimsRuntimeProperties.DisputeWorkbench(true, wireMock.baseUrl(), "secret-key"),
                Duration.ofSeconds(3), Duration.ofMillis(250));
        wireMock.stubFor(post(urlEqualTo("/api/exceptions"))
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withFixedDelay(1500).withBody("{\"exceptionId\":\"1\"}")));
        assertThatThrownBy(() -> timeoutClient.createException(Map.of("claim_id", "1")))
                .isInstanceOf(DisputeWorkbenchException.class);
    }

    @Test
    void deliveryGatewayRedisStreamClientFailsClosedWhenDisabled() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        DeliveryGatewayRedisStreamClient client = new DeliveryGatewayRedisStreamClient(
                redisTemplate,
                new ClaimsRuntimeProperties.DeliveryGateway(
                        false, "redis://localhost:16379", "tracking:events", "group", "http://localhost:8081", null));

        assertThatThrownBy(client::ensureConsumerGroup)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");
        assertThatThrownBy(() -> client.readNewEvents("c", 5, Duration.ofMillis(10)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");
        assertThatThrownBy(() -> client.readPendingEvents("c", 5, Duration.ZERO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");
        assertThatThrownBy(() -> client.acknowledge("1-0"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void deliveryGatewayRedisConfigurationAppliesBoundedTimeouts() {
        DeliveryGatewayRedisConfiguration config = new DeliveryGatewayRedisConfiguration();
        ClaimsRuntimeProperties props = new ClaimsRuntimeProperties(
                "test", "jdbc:postgresql://localhost:15432/returns_claims", "redis://localhost:6379", false,
                new ClaimsRuntimeProperties.Security("s", "p", new ClaimsRuntimeProperties.AdminBootstrap("", "")),
                new ClaimsRuntimeProperties.TenantDefaults("UTC", "USD"),
                new ClaimsRuntimeProperties.Storage("./var/storage"),
                new ClaimsRuntimeProperties.Integrations(
                        new ClaimsRuntimeProperties.DeliveryGateway(
                                false, "redis://localhost:6379/0", "tracking:events", "group", "http://localhost:8081", null),
                        new ClaimsRuntimeProperties.NotificationHub(false, "http://localhost:8090", null),
                        new ClaimsRuntimeProperties.WorkflowEngine(false, "http://localhost:8091", null, null, null),
                        new ClaimsRuntimeProperties.DisputeWorkbench(false, "http://localhost:8092", null)),
                new ClaimsRuntimeProperties.Observability(true, "http://localhost:4318", "INFO"));

        LettuceConnectionFactory factory = config.deliveryGatewayRedisConnectionFactory(props);

        assertThat(factory.getClientConfiguration().getCommandTimeout())
                .isEqualTo(DeliveryGatewayRedisConfiguration.COMMAND_TIMEOUT);
        assertThat(factory.getClientConfiguration().getShutdownTimeout())
                .isEqualTo(DeliveryGatewayRedisConfiguration.SHUTDOWN_TIMEOUT);
        assertThat(factory.getClientConfiguration().getClientOptions()).isPresent();
        assertThat(factory.getClientConfiguration().getClientOptions().get().getSocketOptions().getConnectTimeout())
                .isEqualTo(DeliveryGatewayRedisConfiguration.CONNECT_TIMEOUT);
    }
}
