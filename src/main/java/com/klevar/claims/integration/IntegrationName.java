package com.klevar.claims.integration;

import java.util.Arrays;
import java.util.List;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

public enum IntegrationName {
    DELIVERY_GATEWAY("delivery-gateway"),
    NOTIFICATION_HUB("notification-hub"),
    WORKFLOW_ENGINE("workflow-engine"),
    DISPUTE_WORKBENCH("dispute-workbench");

    private final String value;

    IntegrationName(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public boolean runtimeEnabled(ClaimsRuntimeProperties.Integrations integrations) {
        return switch (this) {
            case DELIVERY_GATEWAY -> Boolean.TRUE.equals(integrations.deliveryGateway().enabled());
            case NOTIFICATION_HUB -> Boolean.TRUE.equals(integrations.notificationHub().enabled());
            case WORKFLOW_ENGINE -> Boolean.TRUE.equals(integrations.workflowEngine().enabled());
            case DISPUTE_WORKBENCH -> Boolean.TRUE.equals(integrations.disputeWorkbench().enabled());
        };
    }

    public static List<IntegrationName> ordered() {
        return Arrays.asList(values());
    }

    public static IntegrationName from(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("integration name is required");
        }
        String normalized = value.strip().toLowerCase(java.util.Locale.ROOT);
        return ordered().stream()
                .filter(name -> name.value.equals(normalized))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported integration name"));
    }
}
