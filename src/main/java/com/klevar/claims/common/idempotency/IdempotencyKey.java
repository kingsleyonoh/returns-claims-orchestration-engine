package com.klevar.claims.common.idempotency;

import java.util.Locale;
import java.util.UUID;

public record IdempotencyKey(UUID tenantId, String operation, String sourceKey, String dedupKey) {

    public IdempotencyKey {
        require(tenantId != null, "tenantId is required");
        require(hasText(operation), "operation is required");
        require(hasText(sourceKey), "sourceKey is required");
        require(hasText(dedupKey), "dedupKey is required");
    }

    public static IdempotencyKey of(UUID tenantId, String operation, String sourceKey) {
        String normalizedOperation = normalize(operation, "operation");
        String normalizedSourceKey = normalize(sourceKey, "sourceKey");
        String dedupKey = normalizedOperation + ":" + tenantId + ":" + normalizedSourceKey;
        return new IdempotencyKey(tenantId, normalizedOperation, normalizedSourceKey, dedupKey);
    }

    private static String normalize(String value, String field) {
        require(hasText(value), field + " is required");
        return value.strip().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
