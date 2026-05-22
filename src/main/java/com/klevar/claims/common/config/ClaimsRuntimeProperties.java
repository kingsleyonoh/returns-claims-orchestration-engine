package com.klevar.claims.common.config;

import java.net.URI;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Currency;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Validated
@ConfigurationProperties(prefix = "claims")
public record ClaimsRuntimeProperties(
        @NotBlank String environment,
        @NotBlank String databaseUrl,
        @NotBlank String redisUrl,
        @NotNull Boolean selfRegistrationEnabled,
        @Valid @NotNull Security security,
        @Valid @NotNull TenantDefaults tenantDefaults,
        @Valid @NotNull Storage storage,
        @Valid @NotNull Integrations integrations,
        @Valid @NotNull Observability observability) {

    @AssertTrue(message = "databaseUrl must be a jdbc:postgresql:// URL")
    public boolean isDatabaseUrlValid() {
        return isJdbcPostgresUrl(databaseUrl);
    }

    @AssertTrue(message = "redisUrl must be a redis:// or rediss:// URL")
    public boolean isRedisUrlValid() {
        return isRedisUrl(redisUrl);
    }

    public record Security(
            @NotBlank String sessionSecret,
            @NotBlank String apiKeyPepper,
            @Valid @NotNull AdminBootstrap adminBootstrap) {
    }

    public record AdminBootstrap(String email, String password) {
    }

    public record TenantDefaults(@NotBlank String timezone, @NotBlank String currency) {

        @AssertTrue(message = "timezone must be a valid IANA timezone")
        public boolean isTimezoneValid() {
            try {
                ZoneId.of(timezone);
                return true;
            } catch (DateTimeException | NullPointerException ex) {
                return false;
            }
        }

        @AssertTrue(message = "currency must be a valid ISO 4217 currency code")
        public boolean isCurrencyValid() {
            try {
                Currency.getInstance(currency);
                return true;
            } catch (IllegalArgumentException | NullPointerException ex) {
                return false;
            }
        }
    }

    public record Storage(@NotBlank String localPath) {
    }

    public record Integrations(
            @Valid @NotNull DeliveryGateway deliveryGateway,
            @Valid @NotNull NotificationHub notificationHub,
            @Valid @NotNull WorkflowEngine workflowEngine,
            @Valid @NotNull DisputeWorkbench disputeWorkbench) {
    }

    public record DeliveryGateway(
            @NotNull Boolean enabled,
            @NotBlank String redisUrl,
            @NotBlank String stream,
            @NotBlank String consumerGroup,
            @NotBlank String apiUrl,
            String apiKey) {

        @AssertTrue(message = "delivery gateway redisUrl must be a redis:// or rediss:// URL")
        public boolean isRedisUrlValid() {
            return isRedisUrl(redisUrl);
        }

        @AssertTrue(message = "delivery gateway apiUrl must be an http:// or https:// URL")
        public boolean isApiUrlValid() {
            return isHttpUrl(apiUrl);
        }

        @AssertTrue(message = "delivery gateway apiKey is required when enabled")
        public boolean isApiKeyPresentWhenEnabled() {
            return !Boolean.TRUE.equals(enabled) || hasText(apiKey);
        }
    }

    public record NotificationHub(@NotNull Boolean enabled, @NotBlank String url, String apiKey) {

        @AssertTrue(message = "notification hub url must be an http:// or https:// URL")
        public boolean isUrlValid() {
            return isHttpUrl(url);
        }

        @AssertTrue(message = "notification hub apiKey is required when enabled")
        public boolean isApiKeyPresentWhenEnabled() {
            return !Boolean.TRUE.equals(enabled) || hasText(apiKey);
        }
    }

    public record WorkflowEngine(
            @NotNull Boolean enabled,
            @NotBlank String url,
            String apiKey,
            String deadlineEscalationId,
            String resolutionActionId) {

        @AssertTrue(message = "workflow engine url must be an http:// or https:// URL")
        public boolean isUrlValid() {
            return isHttpUrl(url);
        }

        @AssertTrue(message = "workflow engine apiKey is required when enabled")
        public boolean isApiKeyPresentWhenEnabled() {
            return !Boolean.TRUE.equals(enabled) || hasText(apiKey);
        }
    }

    public record DisputeWorkbench(@NotNull Boolean enabled, @NotBlank String url, String apiKey) {

        @AssertTrue(message = "dispute workbench url must be an http:// or https:// URL")
        public boolean isUrlValid() {
            return isHttpUrl(url);
        }

        @AssertTrue(message = "dispute workbench apiKey is required when enabled")
        public boolean isApiKeyPresentWhenEnabled() {
            return !Boolean.TRUE.equals(enabled) || hasText(apiKey);
        }
    }

    public record Observability(@NotNull Boolean metricsEnabled, @NotBlank String otlpEndpoint, @NotBlank String logLevel) {

        @AssertTrue(message = "otlpEndpoint must be an http:// or https:// URL")
        public boolean isOtlpEndpointValid() {
            return isHttpUrl(otlpEndpoint);
        }
    }

    private static boolean isJdbcPostgresUrl(String value) {
        if (!hasText(value) || !value.startsWith("jdbc:postgresql://")) {
            return false;
        }
        return isUriWithHost(value.substring("jdbc:".length()), "postgresql");
    }

    private static boolean isRedisUrl(String value) {
        return isUriWithHost(value, "redis") || isUriWithHost(value, "rediss");
    }

    private static boolean isHttpUrl(String value) {
        return isUriWithHost(value, "http") || isUriWithHost(value, "https");
    }

    private static boolean isUriWithHost(String value, String expectedScheme) {
        try {
            URI uri = URI.create(value);
            return expectedScheme.equals(uri.getScheme()) && hasText(uri.getHost());
        } catch (IllegalArgumentException | NullPointerException ex) {
            return false;
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
