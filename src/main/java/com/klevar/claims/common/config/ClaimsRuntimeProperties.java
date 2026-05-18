package com.klevar.claims.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "claims")
public record ClaimsRuntimeProperties(
        String environment,
        Boolean selfRegistrationEnabled,
        Security security,
        TenantDefaults tenantDefaults,
        Storage storage,
        Integrations integrations,
        Observability observability) {

    public record Security(String sessionSecret, String apiKeyPepper, AdminBootstrap adminBootstrap) {
    }

    public record AdminBootstrap(String email, String password) {
    }

    public record TenantDefaults(String timezone, String currency) {
    }

    public record Storage(String localPath) {
    }

    public record Integrations(
            DeliveryGateway deliveryGateway,
            NotificationHub notificationHub,
            WorkflowEngine workflowEngine,
            DisputeWorkbench disputeWorkbench) {
    }

    public record DeliveryGateway(
            Boolean enabled,
            String redisUrl,
            String stream,
            String consumerGroup,
            String apiUrl,
            String apiKey) {
    }

    public record NotificationHub(Boolean enabled, String url, String apiKey) {
    }

    public record WorkflowEngine(
            Boolean enabled,
            String url,
            String apiKey,
            String deadlineEscalationId,
            String resolutionActionId) {
    }

    public record DisputeWorkbench(Boolean enabled, String url, String apiKey) {
    }

    public record Observability(Boolean metricsEnabled, String otlpEndpoint, String logLevel) {
    }
}
