package com.klevar.claims.common.tenant;

import java.util.UUID;

public record TenantContext(UUID tenantId, String slug, String displayName, RequestOrigin origin) {

    public TenantContext {
        require(tenantId != null, "tenantId is required");
        require(hasText(slug), "slug is required");
        require(hasText(displayName), "displayName is required");
        require(origin != null, "origin is required");
        slug = slug.strip();
        displayName = displayName.strip();
    }

    public static TenantContext api(UUID tenantId, String slug, String displayName) {
        return new TenantContext(tenantId, slug, displayName, RequestOrigin.API_KEY);
    }

    public static TenantContext session(UUID tenantId, String slug, String displayName) {
        return new TenantContext(tenantId, slug, displayName, RequestOrigin.SESSION);
    }

    public enum RequestOrigin {
        API_KEY,
        SESSION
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
