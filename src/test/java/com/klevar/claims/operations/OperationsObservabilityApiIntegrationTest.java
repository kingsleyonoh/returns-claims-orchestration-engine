package com.klevar.claims.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.observability.ObservabilityMetrics;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "claims.environment=test",
        "claims.self-registration-enabled=true",
        "claims.security.session-secret=placeholder-session-secret",
        "claims.security.api-key-pepper=placeholder-api-key-pepper",
        "claims.security.admin-bootstrap.email=admin@example.com",
        "claims.security.admin-bootstrap.password=placeholder-admin-password",
        "claims.tenant-defaults.timezone=Europe/London",
        "claims.tenant-defaults.currency=GBP",
        "claims.storage.local-path=./var/storage",
        "claims.integrations.delivery-gateway.enabled=false",
        "claims.integrations.delivery-gateway.stream=tracking:events",
        "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
        "claims.integrations.delivery-gateway.api-url=http://localhost:8081",
        "claims.integrations.delivery-gateway.api-key=",
        "claims.integrations.notification-hub.enabled=false",
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=",
        "claims.integrations.workflow-engine.enabled=false",
        "claims.integrations.workflow-engine.url=http://localhost:8091",
        "claims.integrations.workflow-engine.api-key=",
        "claims.integrations.workflow-engine.deadline-escalation-id=placeholder-workflow-id",
        "claims.integrations.workflow-engine.resolution-action-id=placeholder-workflow-id",
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318/v1/traces",
        "claims.observability.log-level=INFO" })
@AutoConfigureMockMvc
class OperationsObservabilityApiIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_observability_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void dynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("claims.database-url", POSTGRES::getJdbcUrl);
        registry.add("spring.data.redis.url", OperationsObservabilityApiIntegrationTest::redisUrl);
        registry.add("claims.redis-url", OperationsObservabilityApiIntegrationTest::redisUrl);
        registry.add("claims.integrations.delivery-gateway.redis-url", OperationsObservabilityApiIntegrationTest::redisUrl);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObservabilityMetrics metrics;

    @Autowired
    private Environment environment;

    @Test
    void readinessEndpointChecksPostgresAndRedisWithoutTenantApiKey() throws Exception {
        mockMvc.perform(get("/api/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.checks.postgres").value("UP"))
                .andExpect(jsonPath("$.checks.redis").value("UP"))
                .andExpect(content().string(not(containsString("placeholder-api-key-pepper"))))
                .andExpect(content().string(not(containsString("placeholder-session-secret"))));
    }

    @Test
    void readinessServiceReportsDownWhenRedisCannotPing() throws Exception {
        DataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LettuceConnectionFactory badRedis = new LettuceConnectionFactory(
                new RedisStandaloneConfiguration("localhost", unusedLocalPort()));
        badRedis.afterPropertiesSet();
        try {
            ReadinessService.ReadinessResponse response = new ReadinessService(dataSource, badRedis).check();

            assertThat(response.status()).isEqualTo("DOWN");
            assertThat(response.checks()).containsEntry("postgres", "UP").containsEntry("redis", "DOWN");
        } finally {
            badRedis.destroy();
        }
    }

    @Test
    void metricsEndpointExportsPrometheusCountersForOperationalSignals() throws Exception {
        metrics.recordClaimCreated("delivery_exception");
        metrics.recordTrackingEventIngested("dhl", "exception");
        metrics.recordTrackingEventDuplicate("dhl");
        metrics.recordDeadlineBreach("carrier_deadline");
        metrics.recordExportGenerated("csv");
        metrics.recordNotificationFailure("notification-hub");
        metrics.recordWorkflowFailure("workflow-engine");

        String body = mockMvc.perform(get("/api/metrics"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/plain"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertMetricFamilyPresent(body, "claims_created_total");
        assertMetricFamilyPresent(body, "tracking_events_ingested_total");
        assertMetricFamilyPresent(body, "tracking_events_deduped_total");
        assertMetricFamilyPresent(body, "case_deadline_breaches_total");
        assertMetricFamilyPresent(body, "carrier_exports_generated_total");
        assertMetricFamilyPresent(body, "notification_dispatch_failures_total");
        assertMetricFamilyPresent(body, "workflow_dispatch_failures_total");
        assertMetricFamilyAbsent(body, "deadline" + "_breaches_total");
        assertMetricFamilyAbsent(body, "notification" + "_failures_total");
        assertMetricFamilyAbsent(body, "workflow" + "_failures_total");
    }

    @Test
    void operationsEndpointsRejectUnsupportedMethodsAndOtelEndpointIsConfigured() throws Exception {
        mockMvc.perform(post("/api/ready"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(post("/api/metrics"))
                .andExpect(status().isMethodNotAllowed());

        assertThat(environment.getProperty("management.otlp.tracing.endpoint"))
                .isEqualTo("http://localhost:4318/v1/traces");
        assertThat(environment.getProperty("management.tracing.sampling.probability"))
                .isEqualTo("1.0");
    }

    private static void assertMetricFamilyPresent(String body, String metricName) {
        assertThat(body.lines())
                .as("Prometheus family %s should be exposed", metricName)
                .anyMatch(line -> metricLineMatches(line, metricName));
    }

    private static void assertMetricFamilyAbsent(String body, String metricName) {
        assertThat(body.lines())
                .as("Prometheus family %s should not be exposed", metricName)
                .noneMatch(line -> metricLineMatches(line, metricName));
    }

    private static boolean metricLineMatches(String line, String metricName) {
        return line.equals(metricName)
                || line.startsWith(metricName + "{")
                || line.startsWith(metricName + " ")
                || line.startsWith("# HELP " + metricName + " ")
                || line.startsWith("# TYPE " + metricName + " ");
    }

    private static String redisUrl() {
        return "redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379);
    }

    private static int unusedLocalPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
