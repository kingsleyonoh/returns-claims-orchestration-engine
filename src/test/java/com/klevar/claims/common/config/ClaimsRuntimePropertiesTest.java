package com.klevar.claims.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

class ClaimsRuntimePropertiesTest {

    private static final Path ENV_EXAMPLE = Path.of(".env.example");

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesBindingConfig.class)
            .withPropertyValues(
                    "claims.environment=local",
                    "claims.database-url=jdbc:postgresql://localhost:15432/returns_claims",
                    "claims.redis-url=redis://localhost:16379",
                    "claims.self-registration-enabled=true",
                    "claims.security.session-secret=placeholder-session-secret",
                    "claims.security.api-key-pepper=placeholder-api-key-pepper",
                    "claims.security.admin-bootstrap.email=admin@example.com",
                    "claims.security.admin-bootstrap.password=placeholder-admin-password",
                    "claims.tenant-defaults.timezone=UTC",
                    "claims.tenant-defaults.currency=USD",
                    "claims.storage.local-path=./var/storage",
                    "claims.integrations.delivery-gateway.enabled=false",
                    "claims.integrations.delivery-gateway.redis-url=redis://localhost:16379",
                    "claims.integrations.delivery-gateway.stream=tracking:events",
                    "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
                    "claims.integrations.delivery-gateway.api-url=http://localhost:8081",
                    "claims.integrations.delivery-gateway.api-key=your-key-here",
                    "claims.integrations.notification-hub.enabled=false",
                    "claims.integrations.notification-hub.url=http://localhost:8090",
                    "claims.integrations.notification-hub.api-key=your-key-here",
                    "claims.integrations.workflow-engine.enabled=false",
                    "claims.integrations.workflow-engine.url=http://localhost:8091",
                    "claims.integrations.workflow-engine.api-key=your-key-here",
                    "claims.integrations.workflow-engine.deadline-escalation-id=placeholder-workflow-id",
                    "claims.integrations.workflow-engine.resolution-action-id=placeholder-workflow-id",
                    "claims.integrations.dispute-workbench.enabled=false",
                    "claims.integrations.dispute-workbench.url=http://localhost:8092",
                    "claims.integrations.dispute-workbench.api-key=your-key-here",
                    "claims.observability.metrics-enabled=true",
                    "claims.observability.otlp-endpoint=http://localhost:4318",
                    "claims.observability.log-level=INFO");

    @Test
    void bindsDatabaseRedisSessionStorageIntegrationAndObservabilityProperties() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(ClaimsRuntimeProperties.class);

            ClaimsRuntimeProperties properties = context.getBean(ClaimsRuntimeProperties.class);

            assertThat(properties.environment()).isEqualTo("local");
            assertThat(properties.databaseUrl()).isEqualTo("jdbc:postgresql://localhost:15432/returns_claims");
            assertThat(properties.redisUrl()).isEqualTo("redis://localhost:16379");
            assertThat(properties.selfRegistrationEnabled()).isTrue();
            assertThat(properties.security().sessionSecret()).isEqualTo("placeholder-session-secret");
            assertThat(properties.security().apiKeyPepper()).isEqualTo("placeholder-api-key-pepper");
            assertThat(properties.security().adminBootstrap().email()).isEqualTo("admin@example.com");
            assertThat(properties.security().adminBootstrap().password()).isEqualTo("placeholder-admin-password");
            assertThat(properties.tenantDefaults().timezone()).isEqualTo("UTC");
            assertThat(properties.tenantDefaults().currency()).isEqualTo("USD");
            assertThat(properties.storage().localPath()).isEqualTo("./var/storage");
            assertThat(properties.observability().metricsEnabled()).isTrue();
            assertThat(properties.observability().otlpEndpoint()).isEqualTo("http://localhost:4318");
            assertThat(properties.observability().logLevel()).isEqualTo("INFO");
        });
    }

    @Test
    void keepsOptionalPortfolioIntegrationsDisabledByDefault() throws IOException {
        var properties = loadApplicationYaml();

        assertThat(properties.getProperty("claims.integrations.delivery-gateway.enabled"))
                .isEqualTo("${DELIVERY_GATEWAY_ENABLED:false}");
        assertThat(properties.getProperty("claims.integrations.notification-hub.enabled"))
                .isEqualTo("${NOTIFICATION_HUB_ENABLED:false}");
        assertThat(properties.getProperty("claims.integrations.workflow-engine.enabled"))
                .isEqualTo("${WORKFLOW_ENGINE_ENABLED:false}");
        assertThat(properties.getProperty("claims.integrations.dispute-workbench.enabled"))
                .isEqualTo("${DISPUTE_WORKBENCH_ENABLED:false}");
    }

    @Test
    void applicationYamlMapsPrdEnvironmentVariablesToSpringAndClaimsConfiguration() throws IOException {
        var properties = loadApplicationYaml();

        assertThat(properties.getProperty("spring.datasource.url"))
                .isEqualTo("${DATABASE_URL:jdbc:postgresql://localhost:15432/returns_claims}");
        assertThat(properties.getProperty("spring.data.redis.url"))
                .isEqualTo("${REDIS_URL:redis://localhost:16379}");
        assertThat(properties.getProperty("claims.database-url"))
                .isEqualTo("${DATABASE_URL:jdbc:postgresql://localhost:15432/returns_claims}");
        assertThat(properties.getProperty("claims.redis-url"))
                .isEqualTo("${REDIS_URL:redis://localhost:16379}");
        assertThat(properties.getProperty("claims.self-registration-enabled"))
                .isEqualTo("${SELF_REGISTRATION_ENABLED:false}");
        assertThat(properties.getProperty("claims.security.session-secret")).isEqualTo("${SESSION_SECRET:}");
        assertThat(properties.getProperty("claims.security.api-key-pepper")).isEqualTo("${API_KEY_PEPPER:}");
        assertThat(properties.getProperty("claims.security.admin-bootstrap.email"))
                .isEqualTo("${ADMIN_BOOTSTRAP_EMAIL:}");
        assertThat(properties.getProperty("claims.security.admin-bootstrap.password"))
                .isEqualTo("${ADMIN_BOOTSTRAP_PASSWORD:}");
        assertThat(properties.getProperty("claims.storage.local-path"))
                .isEqualTo("${LOCAL_STORAGE_PATH:./var/storage}");
        assertThat(properties.getProperty("management.endpoints.web.exposure.include"))
                .isEqualTo("health,info,prometheus");
        assertThat(properties.getProperty("logging.level.root")).isEqualTo("${LOG_LEVEL:INFO}");
    }

    @Test
    void envExampleDocumentsAllRequiredPrdEnvironmentVariablesWithSafePlaceholders() throws IOException {
        Map<String, String> env = loadEnvExample();

        assertThat(env.keySet()).contains(
                "APP_ENV",
                "PORT",
                "DATABASE_URL",
                "REDIS_URL",
                "SESSION_SECRET",
                "SELF_REGISTRATION_ENABLED",
                "DEFAULT_TENANT_TIMEZONE",
                "DEFAULT_TENANT_CURRENCY",
                "LOCAL_STORAGE_PATH",
                "API_KEY_PEPPER",
                "ADMIN_BOOTSTRAP_EMAIL",
                "ADMIN_BOOTSTRAP_PASSWORD",
                "DELIVERY_GATEWAY_ENABLED",
                "DELIVERY_GATEWAY_REDIS_URL",
                "DELIVERY_GATEWAY_STREAM",
                "DELIVERY_GATEWAY_CONSUMER_GROUP",
                "DELIVERY_GATEWAY_API_URL",
                "DELIVERY_GATEWAY_API_KEY",
                "NOTIFICATION_HUB_ENABLED",
                "NOTIFICATION_HUB_URL",
                "NOTIFICATION_HUB_API_KEY",
                "WORKFLOW_ENGINE_ENABLED",
                "WORKFLOW_ENGINE_URL",
                "WORKFLOW_ENGINE_API_KEY",
                "WORKFLOW_DEADLINE_ESCALATION_ID",
                "WORKFLOW_RESOLUTION_ACTION_ID",
                "DISPUTE_WORKBENCH_ENABLED",
                "DISPUTE_WORKBENCH_URL",
                "DISPUTE_WORKBENCH_API_KEY",
                "OTEL_EXPORTER_OTLP_ENDPOINT",
                "LOG_LEVEL",
                "METRICS_ENABLED");

        assertThat(env.get("DATABASE_URL")).contains("localhost:15432");
        assertThat(env.get("REDIS_URL")).contains("localhost:16379");
        assertThat(env.get("SESSION_SECRET")).contains("placeholder");
        assertThat(env.get("API_KEY_PEPPER")).contains("placeholder");
        assertThat(env.get("DELIVERY_GATEWAY_API_KEY")).isEqualTo("your-key-here");
        assertThat(String.join("\n", env.values())).doesNotContain("xxxxx");
    }

    @Test
    void envExampleKeepsOptionalIntegrationFlagsDisabledForStandaloneLocalOperation() throws IOException {
        Map<String, String> env = loadEnvExample();

        assertThat(env.get("DELIVERY_GATEWAY_ENABLED")).isEqualTo("false");
        assertThat(env.get("NOTIFICATION_HUB_ENABLED")).isEqualTo("false");
        assertThat(env.get("WORKFLOW_ENGINE_ENABLED")).isEqualTo("false");
        assertThat(env.get("DISPUTE_WORKBENCH_ENABLED")).isEqualTo("false");
    }

    private java.util.Properties loadApplicationYaml() throws IOException {
        var resource = new ClassPathResource("application.yml");
        assertThat(resource.exists()).as("application.yml must exist on the runtime classpath").isTrue();

        var factory = new YamlPropertiesFactoryBean();
        factory.setResources(resource);
        factory.afterPropertiesSet();
        return Objects.requireNonNull(factory.getObject());
    }

    private Map<String, String> loadEnvExample() throws IOException {
        assertThat(ENV_EXAMPLE).as(".env.example must document runtime configuration").exists();

        return Files.readAllLines(ENV_EXAMPLE).stream()
                .filter(line -> !line.isBlank())
                .filter(line -> !line.startsWith("#"))
                .map(line -> line.split("=", 2))
                .collect(Collectors.toMap(parts -> parts[0], parts -> parts.length == 2 ? parts[1] : ""));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ClaimsRuntimeProperties.class)
    static class PropertiesBindingConfig {
    }
}
