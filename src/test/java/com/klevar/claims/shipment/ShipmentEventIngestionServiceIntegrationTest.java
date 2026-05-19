package com.klevar.claims.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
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
    void upsertFromEventAutoCreatesSupportedClaimCasesExactlyOnceForRetries() {
        TenantRegistrationResult tenantA = registerTenant("event-ingest-auto-cases-a");
        TenantRegistrationResult tenantB = registerTenant("event-ingest-auto-cases-b");
        TenantContext contextA = TenantContext.api(tenantA.tenantId(), tenantA.slug(), tenantA.displayName());
        TenantContext contextB = TenantContext.api(tenantB.tenantId(), tenantB.slug(), tenantB.displayName());
        AutoCaseExpectation[] expectations = {
                new AutoCaseExpectation("failed_attempt", "failed_attempt", "medium"),
                new AutoCaseExpectation("returned", "return_request", "high"),
                new AutoCaseExpectation("exception", "delivery_exception", "high")
        };

        for (int index = 0; index < expectations.length; index++) {
            AutoCaseExpectation expectation = expectations[index];
            Instant occurredAt = Instant.parse("2026-05-19T13:00:00Z").plusSeconds(index * 60L);
            String trackingNumber = "AUTO-CASE-" + expectation.status();
            var command = command("dhl", trackingNumber, "auto-case-event-" + index,
                    expectation.status(), occurredAt);

            ShipmentEventIngestionService.ShipmentEventAppendResult first =
                    ingestionService.upsertFromEvent(contextA, command);
            ShipmentEventIngestionService.ShipmentEventAppendResult duplicate =
                    ingestionService.upsertFromEvent(contextA, command);

            assertThat(first.inserted()).as(expectation.status() + " first insert").isTrue();
            assertThat(duplicate.inserted()).as(expectation.status() + " duplicate insert").isFalse();
            assertThat(duplicate.eventId()).isEqualTo(first.eventId());
            assertThat(countClaims(tenantA.tenantId(), first.shipmentId(), expectation.caseType()))
                    .as(expectation.status() + " creates exactly one " + expectation.caseType() + " case")
                    .isEqualTo(1);
            assertThat(totalClaimsForShipment(tenantA.tenantId(), first.shipmentId())).isEqualTo(1);
            assertThat(claimPriority(tenantA.tenantId(), first.shipmentId(), expectation.caseType()))
                    .isEqualTo(expectation.priority());
        }

        ShipmentEventIngestionService.ShipmentEventAppendResult tenantBReturned = ingestionService.upsertFromEvent(
                contextB, command("dhl", "AUTO-CASE-returned", "auto-case-event-1", "returned",
                        Instant.parse("2026-05-19T13:01:00Z")));
        assertThat(tenantBReturned.inserted()).isTrue();
        assertThat(countClaims(tenantB.tenantId(), tenantBReturned.shipmentId(), "return_request")).isEqualTo(1);

        for (String status : new String[] {"registered", "in_transit", "out_for_delivery", "delivered", "unknown"}) {
            ShipmentEventIngestionService.ShipmentEventAppendResult unsupported = ingestionService.upsertFromEvent(
                    contextA, command("dhl", "NO-AUTO-" + status, "no-auto-event-" + status, status,
                            Instant.parse("2026-05-19T14:00:00Z")));
            assertThat(unsupported.inserted()).isTrue();
            assertThat(totalClaimsForShipment(tenantA.tenantId(), unsupported.shipmentId()))
                    .as(status + " must remain shipment-event evidence only")
                    .isZero();
        }
    }

    @Test
    void upsertFromEventUpdatesExistingSupportedClaimCaseExactlyOnceForDistinctEvents() {
        TenantRegistrationResult tenant = registerTenant("event-ingest-auto-update");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());

        ShipmentEventIngestionService.ShipmentEventAppendResult first = ingestionService.upsertFromEvent(context,
                command("dpd", "AUTO-UPDATE-FAILED", "auto-update-event-1", "failed_attempt",
                        Instant.parse("2026-05-19T15:00:00Z")));
        ShipmentEventIngestionService.ShipmentEventAppendResult second = ingestionService.upsertFromEvent(context,
                command("dpd", "AUTO-UPDATE-FAILED", "auto-update-event-2", "failed_attempt",
                        Instant.parse("2026-05-19T15:05:00Z")));

        UUID claimId = claimId(tenant.tenantId(), first.shipmentId(), "failed_attempt");
        assertThat(first.inserted()).isTrue();
        assertThat(second.inserted()).isTrue();
        assertThat(countRows("shipment_events", tenant.tenantId())).isEqualTo(2);
        assertThat(countClaims(tenant.tenantId(), first.shipmentId(), "failed_attempt")).isEqualTo(1);
        assertThat(auditActionCount(tenant.tenantId(), claimId, "claim.created")).isEqualTo(1);
        assertThat(auditActionCount(tenant.tenantId(), claimId, "claim.auto_case_updated")).isEqualTo(1);
        assertThat(claimClassification(tenant.tenantId(), claimId))
                .contains("failed_attempt", second.eventId().toString(), "auto-update-event-2");
        assertThat(autoCaseUpdateAfterState(tenant.tenantId(), claimId))
                .contains("failed_attempt", second.eventId().toString(), "auto-update-event-2");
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

    private ShipmentEventIngestionService.UpsertShipmentEventCommand command(String carrier, String trackingNumber,
            String sourceEventId, String status, Instant occurredAt) {
        return new ShipmentEventIngestionService.UpsertShipmentEventCommand(carrier, trackingNumber,
                "ext-" + sourceEventId, "order-" + sourceEventId, sourceEventId, status, occurredAt, "{}", "{}",
                "{}", "{}");
    }

    private int totalClaimsForShipment(UUID tenantId, UUID shipmentId) {
        return jdbcTemplate.queryForObject("""
                select count(*) from claim_cases where tenant_id = ? and shipment_id = ?
                """, Integer.class, tenantId, shipmentId);
    }

    private int countClaims(UUID tenantId, UUID shipmentId, String caseType) {
        return jdbcTemplate.queryForObject("""
                select count(*) from claim_cases where tenant_id = ? and shipment_id = ? and case_type = ?
                """, Integer.class, tenantId, shipmentId, caseType);
    }

    private String claimPriority(UUID tenantId, UUID shipmentId, String caseType) {
        return jdbcTemplate.queryForObject("""
                select priority from claim_cases where tenant_id = ? and shipment_id = ? and case_type = ?
                """, String.class, tenantId, shipmentId, caseType);
    }

    private UUID claimId(UUID tenantId, UUID shipmentId, String caseType) {
        return jdbcTemplate.queryForObject("""
                select id from claim_cases where tenant_id = ? and shipment_id = ? and case_type = ?
                """, UUID.class, tenantId, shipmentId, caseType);
    }

    private String claimClassification(UUID tenantId, UUID claimId) {
        return jdbcTemplate.queryForObject("""
                select classification::text from claim_cases where tenant_id = ? and id = ?
                """, String.class, tenantId, claimId);
    }

    private int auditActionCount(UUID tenantId, UUID entityId, String action) {
        return jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = ?
                """, Integer.class, tenantId, entityId, action);
    }

    private String autoCaseUpdateAfterState(UUID tenantId, UUID entityId) {
        return jdbcTemplate.queryForObject("""
                select after_state::text from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ?
                  and action = 'claim.auto_case_updated'
                """, String.class, tenantId, entityId);
    }

    private record AutoCaseExpectation(String status, String caseType, String priority) {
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
