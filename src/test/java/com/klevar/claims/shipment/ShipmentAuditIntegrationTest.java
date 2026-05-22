package com.klevar.claims.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ShipmentAuditIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShipmentEventIngestionService eventIngestionService;

    @Test
    void manualShipmentCreationWritesTenantScopedAuditHistory() throws Exception {
        TenantRegistrationResult tenant = registerTenant("shipment-audit-api");

        String createdBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"manual","trackingNumber":"AUDIT-SHIP-1","currentStatus":"registered"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID shipmentId = UUID.fromString(objectMapper.readTree(createdBody).get("id").asText());

        Integer auditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'shipment' and entity_id = ? and action = 'shipment.created'
                """, Integer.class, tenant.tenantId(), shipmentId);
        assertThat(auditCount).isEqualTo(1);

        String afterState = jdbcTemplate.queryForObject("""
                select after_state::text from audit_log
                where tenant_id = ? and entity_type = 'shipment' and entity_id = ? and action = 'shipment.created'
                """, String.class, tenant.tenantId(), shipmentId);
        assertThat(afterState).contains("AUDIT-SHIP-1", "manual", "registered");
    }

    @Test
    void shipmentEventAppendWritesAuditAndAutoCaseOnlyForInsertedDeduplicatedEvents() {
        TenantRegistrationResult tenant = registerTenant("shipment-audit-event");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
        ShipmentEventIngestionService.UpsertShipmentEventCommand command =
                new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                        "dhl", "AUDIT-EVENT-1", "ext-audit-1", "order-audit-1", "event-audit-1",
                        "exception", Instant.parse("2026-05-19T10:00:00Z"),
                        "{\"detail\":\"exception scan\"}", "{}", "{}", "{}");

        ShipmentEventIngestionService.ShipmentEventAppendResult first =
                eventIngestionService.upsertFromEvent(context, command);
        ShipmentEventIngestionService.ShipmentEventAppendResult duplicate =
                eventIngestionService.upsertFromEvent(context, command);

        assertThat(first.inserted()).isTrue();
        assertThat(duplicate.inserted()).isFalse();
        Integer eventAuditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'shipment_event' and entity_id = ? and action = 'shipment_event.appended'
                """, Integer.class, tenant.tenantId(), first.eventId());
        assertThat(eventAuditCount).isEqualTo(1);

        Integer shipmentAuditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'shipment' and entity_id = ? and action in ('shipment.created', 'shipment.updated')
                """, Integer.class, tenant.tenantId(), first.shipmentId());
        assertThat(shipmentAuditCount).isEqualTo(1);

        Integer claimCount = jdbcTemplate.queryForObject("""
                select count(*) from claim_cases
                where tenant_id = ? and shipment_id = ? and case_type = 'delivery_exception'
                """, Integer.class, tenant.tenantId(), first.shipmentId());
        assertThat(claimCount).isEqualTo(1);

        String claimAfterState = jdbcTemplate.queryForObject("""
                select after_state::text from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and action = 'claim.created'
                """, String.class, tenant.tenantId());
        assertThat(claimAfterState).contains(first.shipmentId().toString(), first.eventId().toString(), "classification");
    }
}
