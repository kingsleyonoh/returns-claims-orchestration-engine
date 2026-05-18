package com.klevar.claims.tenant;

import java.util.UUID;

public record TenantRegistrationResult(
        UUID tenantId,
        String slug,
        String displayName,
        String adminUserEmail,
        String apiKey) {

    public TenantRegistrationResult {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        requireText(slug, "slug is required");
        requireText(displayName, "displayName is required");
        requireText(adminUserEmail, "adminUserEmail is required");
        requireText(apiKey, "apiKey is required");
    }

    private static void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }
}
