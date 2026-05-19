package com.klevar.claims.demo;

public record DemoSeedConfiguration(
        String tenantSlug,
        String tenantDisplayName,
        String tenantLegalName,
        String adminEmail,
        String adminDisplayName,
        String timezone,
        String currency,
        String rawApiKey,
        String apiKeyPepper) {

    public DemoSeedConfiguration {
        tenantSlug = requireText(tenantSlug, "tenantSlug").strip().toLowerCase();
        tenantDisplayName = requireText(tenantDisplayName, "tenantDisplayName").strip();
        tenantLegalName = blankToNull(tenantLegalName);
        adminEmail = requireText(adminEmail, "adminEmail").strip().toLowerCase();
        adminDisplayName = requireText(adminDisplayName, "adminDisplayName").strip();
        timezone = defaultText(timezone, "UTC");
        currency = defaultText(currency, "USD").toUpperCase();
        rawApiKey = requireText(rawApiKey, "rawApiKey").strip();
        apiKeyPepper = requireText(apiKeyPepper, "apiKeyPepper").strip();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static String defaultText(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
