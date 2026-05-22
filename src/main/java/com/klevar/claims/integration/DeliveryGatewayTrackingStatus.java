package com.klevar.claims.integration;

import java.util.Set;

final class DeliveryGatewayTrackingStatus {

    private static final Set<String> SUPPORTED_STATUSES = Set.of(
            "registered", "in_transit", "out_for_delivery", "delivered",
            "failed_attempt", "returned", "exception", "unknown");

    private DeliveryGatewayTrackingStatus() {
    }

    static String requireSupported(String status) {
        String normalized = requireText(status, "status").toLowerCase();
        if (!SUPPORTED_STATUSES.contains(normalized)) {
            throw new IllegalArgumentException("status must be one of " + SUPPORTED_STATUSES);
        }
        return normalized;
    }

    static String requireText(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required");
        }
        return value.trim();
    }

    static String nullableText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
