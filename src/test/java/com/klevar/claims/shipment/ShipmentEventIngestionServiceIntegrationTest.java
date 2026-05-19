package com.klevar.claims.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ShipmentEventIngestionServiceIntegrationTest extends ApiIntegrationTestSupport {

    @jakarta.annotation.Resource
    private ShipmentEventIngestionService ingestionService;

    @Test
    void upsertFromEventCreatesShipmentAndDeduplicatesRetriesWithinTenant() {
        TenantRegistrationResult tenantA = registerTenant("event-ingest-a");
        TenantRegistrationResult tenantB = registerTenant("event-ingest-b");
        TenantContext contextA = TenantContext.api(tenantA.tenantId(), tenantA.slug(), tenantA.displayName());
        TenantContext contextB = TenantContext.api(tenantB.tenantId(), tenantB.slug(), tenantB.displayName());
        Instant occurredAt = Instant.parse("2026-05-19T10:15:30Z");

        ShipmentEventIngestionService.ShipmentEventAppendResult first = ingestionService.upsertFromEvent(contextA,
                new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                        "DHL", " TRACK-100 ", "ext-100", "order-100", "gateway-event-1",
                        "exception", occurredAt, "{\"carrierCode\":\"EXC\"}", "{\"name\":\"Ada Recipient\"}",
                        "{\"city\":\"Berlin\"}", "{\"source\":\"gateway\"}"));
        ShipmentEventIngestionService.ShipmentEventAppendResult duplicate = ingestionService.upsertFromEvent(contextA,
                new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                        "dhl", "TRACK-100", "ext-100", "order-100", "gateway-event-1",
                        "delivered", occurredAt.plusSeconds(60), "{\"carrierCode\":\"DEL\"}", "{}", "{}", "{}"));
        ingestionService.upsertFromEvent(contextB, new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                "dhl", "TRACK-100", null, null, "gateway-event-1", "returned", occurredAt, "{}", "{}", "{}", "{}"));

        assertThat(first.inserted()).isTrue();
        assertThat(duplicate.inserted()).isFalse();
        assertThat(duplicate.eventId()).isEqualTo(first.eventId());
        assertThat(countRows("shipments", tenantA.tenantId())).isEqualTo(1);
        assertThat(countRows("shipment_events", tenantA.tenantId())).isEqualTo(1);
        assertThat(countRows("shipment_events", tenantB.tenantId())).isEqualTo(1);
        assertThat(currentStatus(tenantA.tenantId(), "TRACK-100")).isEqualTo("exception");
        assertThat(lastEventAt(tenantA.tenantId(), "TRACK-100")).isEqualTo(occurredAt);
    }

    @Test
    void concurrentDuplicateEventDoesNotMutateShipmentAfterDeduplicationRejectsIt() throws Exception {
        TenantRegistrationResult tenant = registerTenant("event-ingest-concurrent");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
        Instant occurredAt = Instant.parse("2026-05-19T12:00:00Z");
        installSlowEventInsertTrigger();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ShipmentEventIngestionService.ShipmentEventAppendResult> first = executor.submit(() ->
                    ingestionService.upsertFromEvent(context,
                            new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                                    "dhl", "TRACK-RACE", "ext-original", "order-original", "race-event-1",
                                    "exception", occurredAt, "{\"source\":\"original\"}",
                                    "{\"name\":\"Original Recipient\"}", "{\"city\":\"Berlin\"}",
                                    "{\"source\":\"original\"}")));
            Thread.sleep(100);
            Future<ShipmentEventIngestionService.ShipmentEventAppendResult> duplicate = executor.submit(() ->
                    ingestionService.upsertFromEvent(context,
                            new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                                    "dhl", "TRACK-RACE", "ext-duplicate", "order-duplicate", "race-event-1",
                                    "delivered", occurredAt.plusSeconds(60), "{\"source\":\"duplicate\"}",
                                    "{\"name\":\"Duplicate Recipient\"}", "{\"city\":\"Paris\"}",
                                    "{\"source\":\"duplicate\"}")));

            ShipmentEventIngestionService.ShipmentEventAppendResult firstResult = first.get(5, TimeUnit.SECONDS);
            ShipmentEventIngestionService.ShipmentEventAppendResult duplicateResult = duplicate.get(5, TimeUnit.SECONDS);

            assertThat(firstResult.inserted()).isTrue();
            assertThat(duplicateResult.inserted()).isFalse();
            assertThat(duplicateResult.eventId()).isEqualTo(firstResult.eventId());
            assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(1);
            assertThat(currentStatus(tenant.tenantId(), "TRACK-RACE")).isEqualTo("exception");
            assertThat(shipmentField(tenant.tenantId(), "TRACK-RACE", "external_shipment_id")).isEqualTo("ext-original");
            assertThat(shipmentField(tenant.tenantId(), "TRACK-RACE", "order_reference")).isEqualTo("order-original");
            assertThat(shipmentJson(tenant.tenantId(), "TRACK-RACE", "recipient_snapshot")).contains("Original Recipient");
            assertThat(shipmentJson(tenant.tenantId(), "TRACK-RACE", "recipient_snapshot")).doesNotContain("Duplicate Recipient");
            assertThat(shipmentJson(tenant.tenantId(), "TRACK-RACE", "metadata")).contains("original");
            assertThat(shipmentJson(tenant.tenantId(), "TRACK-RACE", "metadata")).doesNotContain("duplicate");
        } finally {
            executor.shutdownNow();
            dropSlowEventInsertTrigger();
        }
    }

    @Test
    void upsertFromEventRejectsInvalidEventWithoutPersistingPartialShipment() {
        TenantRegistrationResult tenant = registerTenant("event-ingest-invalid");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());

        assertThatThrownBy(() -> ingestionService.upsertFromEvent(context,
                new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                        "dhl", "TRACK-BAD", null, null, "event-bad", "lost", Instant.parse("2026-05-19T10:00:00Z"),
                        "{}", "{}", "{}", "{}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("status");

        assertThat(countRows("shipments", tenant.tenantId())).isZero();
        assertThat(countRows("shipment_events", tenant.tenantId())).isZero();
    }

    private int countRows(String table, java.util.UUID tenantId) {
        return jdbcTemplate.queryForObject("select count(*) from " + table + " where tenant_id=?", Integer.class, tenantId);
    }

    private String currentStatus(java.util.UUID tenantId, String trackingNumber) {
        return jdbcTemplate.queryForObject("select current_status from shipments where tenant_id=? and tracking_number=?",
                String.class, tenantId, trackingNumber);
    }

    private Instant lastEventAt(java.util.UUID tenantId, String trackingNumber) {
        return jdbcTemplate.queryForObject("select last_event_at from shipments where tenant_id=? and tracking_number=?",
                (rs, rowNum) -> rs.getTimestamp(1).toInstant(), tenantId, trackingNumber);
    }

    private String shipmentField(java.util.UUID tenantId, String trackingNumber, String field) {
        return jdbcTemplate.queryForObject("select " + field + " from shipments where tenant_id=? and tracking_number=?",
                String.class, tenantId, trackingNumber);
    }

    private String shipmentJson(java.util.UUID tenantId, String trackingNumber, String field) {
        return jdbcTemplate.queryForObject("select " + field + "::text from shipments where tenant_id=? and tracking_number=?",
                String.class, tenantId, trackingNumber);
    }

    private void installSlowEventInsertTrigger() {
        jdbcTemplate.execute("""
                create or replace function slow_shipment_event_insert_for_test()
                returns trigger as $$
                begin
                    perform pg_sleep(0.45);
                    return new;
                end;
                $$ language plpgsql
                """);
        jdbcTemplate.execute("""
                create trigger slow_shipment_event_insert_for_test
                before insert on shipment_events
                for each row execute function slow_shipment_event_insert_for_test()
                """);
    }

    private void dropSlowEventInsertTrigger() {
        jdbcTemplate.execute("drop trigger if exists slow_shipment_event_insert_for_test on shipment_events");
        jdbcTemplate.execute("drop function if exists slow_shipment_event_insert_for_test()");
    }
}
