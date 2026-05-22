package com.klevar.claims.common.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class TenantContextTest {

    @Test
    void apiTenantContextCarriesTenantIdentityAndRequestOrigin() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        TenantContext context = TenantContext.api(tenantId, "tenant-a", "Atlas Returns GmbH");

        assertThat(context.tenantId()).isEqualTo(tenantId);
        assertThat(context.slug()).isEqualTo("tenant-a");
        assertThat(context.displayName()).isEqualTo("Atlas Returns GmbH");
        assertThat(context.origin()).isEqualTo(TenantContext.RequestOrigin.API_KEY);
    }

    @Test
    void rejectsMissingTenantIdentitySoQueriesCannotRunUnscoped() {
        assertThatThrownBy(() -> TenantContext.api(null, "tenant-a", "Atlas Returns GmbH"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenantId is required");
    }

    @Test
    void rejectsBlankTenantSlugSoContextIsNotAmbiguous() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        assertThatThrownBy(() -> TenantContext.session(tenantId, " ", "Atlas Returns GmbH"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("slug is required");
    }
}
