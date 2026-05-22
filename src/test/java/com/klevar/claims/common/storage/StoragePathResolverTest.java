package com.klevar.claims.common.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class StoragePathResolverTest {

    private final StoragePathResolver resolver = new StoragePathResolver(Path.of("./var/storage"));

    @Test
    void resolvesTenantScopedStoragePathUnderConfiguredRoot() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        Path path = resolver.resolveTenantPath(tenantId, StorageCategory.EVIDENCE, "case-123/photo.png");

        assertThat(path).isEqualTo(Path.of("./var/storage")
                .toAbsolutePath()
                .normalize()
                .resolve("tenants")
                .resolve(tenantId.toString())
                .resolve("evidence")
                .resolve("case-123/photo.png")
                .normalize());
    }

    @Test
    void rejectsTraversalOutsideTheConfiguredStorageRoot() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        assertThatThrownBy(() -> resolver.resolveTenantPath(tenantId, StorageCategory.EXPORTS, "../../secrets.txt"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("storage key must stay within tenant storage root");
    }

    @Test
    void rejectsBlankStorageKeysBecauseArtifactsNeedStableNames() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        assertThatThrownBy(() -> resolver.resolveTenantPath(tenantId, StorageCategory.EXPORTS, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("storageKey is required");
    }
}
