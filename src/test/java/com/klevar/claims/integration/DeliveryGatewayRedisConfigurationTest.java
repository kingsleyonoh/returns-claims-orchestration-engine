package com.klevar.claims.integration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

class DeliveryGatewayRedisConfigurationTest {

    private final DeliveryGatewayRedisConfiguration configuration = new DeliveryGatewayRedisConfiguration();

    @Test
    void redissDeliveryGatewayUrlsEnableTlsWithoutChangingRedisUrls() {
        LettuceConnectionFactory tlsFactory = connectionFactory("rediss://secure-redis.example:6380/2");
        LettuceConnectionFactory plaintextFactory = connectionFactory("redis://redis.example:6379/1");

        assertThat(tlsFactory.isUseSsl()).isTrue();
        assertThat(tlsFactory.getStandaloneConfiguration().getPort()).isEqualTo(6380);
        assertThat(tlsFactory.getStandaloneConfiguration().getDatabase()).isEqualTo(2);
        assertThat(plaintextFactory.isUseSsl()).isFalse();
    }

    @Test
    void passwordOnlyRedisUrlsDoNotKeepLeadingColonInPassword() {
        LettuceConnectionFactory factory = connectionFactory("redis://:redis-password@redis.example:6379/0");

        assertThat(factory.getStandaloneConfiguration().getUsername()).isNull();
        assertThat(String.valueOf(factory.getStandaloneConfiguration().getPassword().get())).isEqualTo("redis-password");
    }

    @Test
    void usernamePasswordRedisUrlsSetBothCredentials() {
        LettuceConnectionFactory factory = connectionFactory("redis://redis-user:redis-password@redis.example:6379/0");

        assertThat(factory.getStandaloneConfiguration().getUsername()).isEqualTo("redis-user");
        assertThat(String.valueOf(factory.getStandaloneConfiguration().getPassword().get())).isEqualTo("redis-password");
    }

    private LettuceConnectionFactory connectionFactory(String redisUrl) {
        return configuration.deliveryGatewayRedisConnectionFactory(runtimeProperties(redisUrl));
    }

    private ClaimsRuntimeProperties runtimeProperties(String deliveryGatewayRedisUrl) {
        return new ClaimsRuntimeProperties(
                "test",
                "jdbc:postgresql://localhost:15432/returns_claims",
                "redis://localhost:6379",
                true,
                new ClaimsRuntimeProperties.Security(
                        "placeholder-session-secret",
                        "placeholder-api-key-pepper",
                        new ClaimsRuntimeProperties.AdminBootstrap("admin@example.com", "placeholder-admin-password")),
                new ClaimsRuntimeProperties.TenantDefaults("UTC", "USD"),
                new ClaimsRuntimeProperties.Storage("./var/storage"),
                new ClaimsRuntimeProperties.Integrations(
                        new ClaimsRuntimeProperties.DeliveryGateway(
                                true,
                                deliveryGatewayRedisUrl,
                                "tracking:events",
                                "returns-claims-engine",
                                "http://localhost:8081",
                                "placeholder-delivery-gateway-key"),
                        new ClaimsRuntimeProperties.NotificationHub(
                                false, "http://localhost:8082", null),
                        new ClaimsRuntimeProperties.WorkflowEngine(
                                false, "http://localhost:8083", null, null, null),
                        new ClaimsRuntimeProperties.DisputeWorkbench(
                                false, "http://localhost:8084", null)),
                new ClaimsRuntimeProperties.Observability(true, "http://localhost:4318", "INFO"));
    }
}
