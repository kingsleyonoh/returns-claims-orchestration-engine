package com.klevar.claims.tenant;

public record GeneratedApiKey(String rawKey, String hash) {

    public GeneratedApiKey {
        if (!hasText(rawKey)) {
            throw new IllegalArgumentException("rawKey is required");
        }
        if (!hasText(hash)) {
            throw new IllegalArgumentException("hash is required");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
