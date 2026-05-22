package com.klevar.claims.common.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class IdempotencyKeyTest {

    @Test
    void buildsTenantScopedDeduplicationKeyFromOperationAndSourceKey() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        IdempotencyKey key = IdempotencyKey.of(tenantId, "shipment-event", " DHL : EVT-123 ");

        assertThat(key.tenantId()).isEqualTo(tenantId);
        assertThat(key.operation()).isEqualTo("shipment-event");
        assertThat(key.sourceKey()).isEqualTo("dhl:evt-123");
        assertThat(key.dedupKey()).isEqualTo("shipment-event:11111111-1111-4111-8111-111111111111:dhl:evt-123");
    }

    @Test
    void keepsDifferentTenantKeysDistinctForTheSameSourceEvent() {
        UUID tenantA = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID tenantB = UUID.fromString("22222222-2222-4222-8222-222222222222");

        IdempotencyKey a = IdempotencyKey.of(tenantA, "shipment-event", "evt-123");
        IdempotencyKey b = IdempotencyKey.of(tenantB, "shipment-event", "evt-123");

        assertThat(a.dedupKey()).isNotEqualTo(b.dedupKey());
    }

    @Test
    void rejectsBlankSourceKeysBecauseDuplicatesCouldNotBeDetected() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");

        assertThatThrownBy(() -> IdempotencyKey.of(tenantId, "shipment-event", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sourceKey is required");
    }
}
