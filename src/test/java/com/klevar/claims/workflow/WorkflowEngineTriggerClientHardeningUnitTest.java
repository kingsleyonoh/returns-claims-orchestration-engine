package com.klevar.claims.workflow;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowEngineTriggerClientHardeningUnitTest {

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
    void failsClosedWhenDisabledBlocksRedirectsEnforcesTimeoutsAndRejectsTraversalIds() {
        WorkflowTrigger trigger = new WorkflowTrigger(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "deadline_escalation", "pending", objectMapper.createObjectNode(), null);

        WorkflowEngineTriggerClient disabled = new WorkflowEngineTriggerClient(
                new ClaimsRuntimeProperties.WorkflowEngine(false, wireMock.baseUrl(), "key", "wf-1", "wf-2"));
        assertThatThrownBy(() -> disabled.trigger(trigger))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("disabled");

        WorkflowEngineTriggerClient traversal = new WorkflowEngineTriggerClient(
                new ClaimsRuntimeProperties.WorkflowEngine(true, wireMock.baseUrl(), "key", "../admin", "wf-2"));
        assertThatThrownBy(() -> traversal.trigger(trigger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid path characters");

        WorkflowEngineTriggerClient redirectClient = new WorkflowEngineTriggerClient(
                new ClaimsRuntimeProperties.WorkflowEngine(true, wireMock.baseUrl(), "secret-key", "wf-1", "wf-2"),
                Duration.ofSeconds(10), Duration.ofSeconds(10));

        wireMock.stubFor(post(urlEqualTo("/api/workflows/wf-1/executions"))
                .willReturn(aResponse().withStatus(302).withHeader("Location", wireMock.baseUrl() + "/stolen")));
        assertThatThrownBy(() -> redirectClient.trigger(trigger))
                .isInstanceOf(EcosystemHttpClientFactory.OutboundRedirectBlockedException.class);
        wireMock.verify(0, postRequestedFor(urlEqualTo("/stolen")));

        wireMock.resetAll();
        WorkflowEngineTriggerClient timeoutClient = new WorkflowEngineTriggerClient(
                new ClaimsRuntimeProperties.WorkflowEngine(true, wireMock.baseUrl(), "secret-key", "wf-1", "wf-2"),
                Duration.ofSeconds(3), Duration.ofMillis(250));
        wireMock.stubFor(post(urlEqualTo("/api/workflows/wf-1/executions"))
                .willReturn(aResponse()
                        .withStatus(202)
                        .withHeader("Content-Type", "application/json")
                        .withFixedDelay(1500)
                        .withBody("{\"executionId\":\"1\"}")));
        Instant started = Instant.now();
        assertThatThrownBy(() -> timeoutClient.trigger(trigger))
                .isInstanceOf(RestClientException.class)
                .hasRootCauseInstanceOf(SocketTimeoutException.class);
        assertThat(Duration.between(started, Instant.now())).isLessThan(Duration.ofMillis(1200));
    }
}
