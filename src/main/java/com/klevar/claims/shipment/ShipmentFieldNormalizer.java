package com.klevar.claims.shipment;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;

final class ShipmentFieldNormalizer {

    static final Set<String> CARRIERS = Set.of("dhl", "dpd", "gls", "manual");
    static final Set<String> STATUSES = Set.of("registered", "in_transit", "out_for_delivery",
            "delivered", "failed_attempt", "returned", "exception", "unknown");

    private ShipmentFieldNormalizer() {
    }

    static String carrier(String value) {
        return normalize(value, CARRIERS, "carrier");
    }

    static String status(String value, String defaultStatus) {
        if ((value == null || value.isBlank()) && defaultStatus != null) {
            return defaultStatus;
        }
        return normalize(value, STATUSES, "status");
    }

    static String requiredText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    static String nullableText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    static Instant requiredInstant(Instant value, String field) {
        if (value == null) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    static String json(String value, ObjectMapper objectMapper, String field) {
        String resolved = value == null || value.isBlank() ? "{}" : value;
        try {
            objectMapper.readTree(resolved);
            return resolved;
        } catch (Exception ex) {
            throw new IllegalArgumentException(field + " must be valid JSON");
        }
    }

    private static String normalize(String value, Set<String> allowed, String field) {
        String normalized = requiredText(value, field).toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException(field + " is not supported");
        }
        return normalized;
    }
}
