package com.klevar.claims.common.storage;

import java.nio.file.Path;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Component
public class StoragePathResolver {

    private final Path storageRoot;

    @Autowired
    public StoragePathResolver(ClaimsRuntimeProperties properties) {
        this(Path.of(properties.storage().localPath()));
    }

    public StoragePathResolver(Path storageRoot) {
        if (storageRoot == null) {
            throw new IllegalArgumentException("storageRoot is required");
        }
        this.storageRoot = storageRoot.toAbsolutePath().normalize();
    }

    public Path resolveTenantPath(UUID tenantId, StorageCategory category, String storageKey) {
        require(tenantId != null, "tenantId is required");
        require(category != null, "category is required");
        require(hasText(storageKey), "storageKey is required");

        Path tenantRoot = storageRoot
                .resolve("tenants")
                .resolve(tenantId.toString())
                .resolve(category.pathSegment())
                .normalize();
        Path candidate = tenantRoot.resolve(storageKey.strip()).normalize();
        require(candidate.startsWith(tenantRoot), "storage key must stay within tenant storage root");
        return candidate;
    }

    public Path storageRoot() {
        return storageRoot;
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
