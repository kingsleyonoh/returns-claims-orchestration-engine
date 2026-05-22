package com.klevar.claims.common.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class AuditEventTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-05-18T09:30:00Z"), ZoneOffset.UTC);

    @Test
    void createsTenantScopedAuditEventWithInjectedClockTimestamp() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID entityId = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

        AuditEvent event = AuditEvent.record(
                tenantId,
                AuditEvent.Actor.apiKey("api-key:fingerprint-123"),
                "shipment",
                entityId,
                "created",
                Map.of("status", "registered"),
                Map.of("status", "exception"),
                clock);

        assertThat(event.tenantId()).isEqualTo(tenantId);
        assertThat(event.actor().type()).isEqualTo("api_key");
        assertThat(event.actor().id()).isEqualTo("api-key:fingerprint-123");
        assertThat(event.entityType()).isEqualTo("shipment");
        assertThat(event.entityId()).isEqualTo(entityId);
        assertThat(event.action()).isEqualTo("created");
        assertThat(event.createdAt()).isEqualTo(Instant.parse("2026-05-18T09:30:00Z"));
    }

    @Test
    void rejectsMissingActorSoAuditHistoryAlwaysHasOwnership() {
        UUID tenantId = UUID.fromString("11111111-1111-4111-8111-111111111111");
        UUID entityId = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

        assertThatThrownBy(() -> AuditEvent.record(
                tenantId,
                null,
                "shipment",
                entityId,
                "created",
                Map.of(),
                Map.of(),
                clock))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("actor is required");
    }
}
