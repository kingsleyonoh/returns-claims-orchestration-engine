package com.klevar.claims.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ClaimsRuntimePropertiesValidationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(PropertiesBindingConfig.class);

    @Test
    void acceptsValidRuntimeConfiguration() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ClaimsRuntimeProperties.class);
                });
    }

    @Test
    void rejectsMissingRequiredSecuritySecrets() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .withPropertyValues(
                        "claims.security.session-secret=",
                        "claims.security.api-key-pepper=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = stackTrace(context.getStartupFailure());
                    assertThat(failure).contains("security.sessionSecret");
                    assertThat(failure).contains("security.apiKeyPepper");
                });
    }

    @Test
    void rejectsInvalidDatabaseRedisAndHttpUrls() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .withPropertyValues(
                        "claims.database-url=http://localhost:15432/returns_claims",
                        "claims.redis-url=not-a-redis-url",
                        "claims.integrations.notification-hub.url=ftp://localhost:8090")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = stackTrace(context.getStartupFailure());
                    assertThat(failure).contains("databaseUrlValid");
                    assertThat(failure).contains("redisUrlValid");
                    assertThat(failure).contains("urlValid");
                });
    }

    @Test
    void rejectsBadBooleanValues() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .withPropertyValues("claims.self-registration-enabled=not-a-boolean")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(stackTrace(context.getStartupFailure())).contains("self-registration-enabled");
                });
    }

    @Test
    void rejectsInvalidTenantDefaultCurrencyAndTimezoneValues() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .withPropertyValues(
                        "claims.tenant-defaults.currency=USDX",
                        "claims.tenant-defaults.timezone=No/SuchZone")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = stackTrace(context.getStartupFailure());
                    assertThat(failure).contains("currencyValid");
                    assertThat(failure).contains("timezoneValid");
                });
    }

    @Test
    void rejectsEnabledOptionalIntegrationsWithoutApiKeys() {
        contextRunner
                .withPropertyValues(validConfiguration())
                .withPropertyValues(
                        "claims.integrations.delivery-gateway.enabled=true",
                        "claims.integrations.delivery-gateway.api-key=",
                        "claims.integrations.notification-hub.enabled=true",
                        "claims.integrations.notification-hub.api-key=",
                        "claims.integrations.workflow-engine.enabled=true",
                        "claims.integrations.workflow-engine.api-key=",
                        "claims.integrations.dispute-workbench.enabled=true",
                        "claims.integrations.dispute-workbench.api-key=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(stackTrace(context.getStartupFailure())).contains("apiKeyPresentWhenEnabled");
                });
    }

    private String stackTrace(Throwable throwable) {
        StringWriter writer = new StringWriter();
        throwable.printStackTrace(new PrintWriter(writer));
        return writer.toString();
    }

    private String[] validConfiguration() {
        return new String[] {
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
                "claims.observability.otlp-endpoint=http://localhost:4318",
                "claims.observability.log-level=INFO"
        };
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ClaimsRuntimeProperties.class)
    static class PropertiesBindingConfig {
    }
}
