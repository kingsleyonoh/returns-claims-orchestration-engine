package com.klevar.claims.claim;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

final class ClaimFieldNormalizer {

    static final Set<String> CASE_TYPES = Set.of("failed_attempt", "return_request", "delivery_exception",
            "incorrect_address", "customer_refund", "carrier_reimbursement", "lost_parcel", "damage_claim");
    static final Set<String> PRIORITIES = Set.of("low", "medium", "high", "urgent");

    private ClaimFieldNormalizer() {
    }

    static String caseType(String value) {
        return normalize(value, CASE_TYPES, "caseType");
    }

    static String priority(String value) {
        if (value == null || value.isBlank()) {
            return "medium";
        }
        return normalize(value, PRIORITIES, "priority");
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

    static String currency(String value, String tenantDefault) {
        String resolved = value == null || value.isBlank() ? tenantDefault : value;
        Currency.getInstance(resolved.toUpperCase(Locale.ROOT));
        return resolved.toUpperCase(Locale.ROOT);
    }

    static BigDecimal amount(BigDecimal value, String field) {
        if (value == null) {
            return null;
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException(field + " must be greater than or equal to 0");
        }
        return value;
    }

    static UUID nullableUuid(UUID value) {
        return value;
    }

    static Instant nullableInstant(Instant value) {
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
