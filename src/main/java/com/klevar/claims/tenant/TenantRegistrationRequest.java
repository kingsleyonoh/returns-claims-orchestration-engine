package com.klevar.claims.tenant;

public record TenantRegistrationRequest(
        String slug,
        String displayName,
        String legalName,
        String adminEmail,
        String adminDisplayName,
        String adminPasswordHash,
        String timezone,
        String defaultCurrency,
        String selfRegistrationSource) {

    public TenantRegistrationRequest {
        requireText(slug, "slug is required");
        requireText(displayName, "displayName is required");
        requireText(adminEmail, "adminEmail is required");
        requireText(adminDisplayName, "adminDisplayName is required");
        slug = slug.strip().toLowerCase();
        displayName = displayName.strip();
        legalName = blankToNull(legalName);
        adminEmail = adminEmail.strip().toLowerCase();
        adminDisplayName = adminDisplayName.strip();
        adminPasswordHash = blankToNull(adminPasswordHash);
        timezone = blankToNull(timezone);
        defaultCurrency = blankToNull(defaultCurrency);
        if (defaultCurrency != null) {
            defaultCurrency = defaultCurrency.strip().toUpperCase();
        }
        selfRegistrationSource = blankToNull(selfRegistrationSource);
    }

    private static void requireText(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(message);
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
