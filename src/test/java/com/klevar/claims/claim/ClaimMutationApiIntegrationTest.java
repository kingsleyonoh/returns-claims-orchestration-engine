package com.klevar.claims.claim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimMutationApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void patchUpdatesMutableClaimFieldsAndAuditsTenantScopedChange() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claim-patch-a");
        TenantRegistrationResult tenantB = registerTenant("claim-patch-b");
        String claimId = createClaim(tenantA, "Patch original summary");

        mockMvc.perform(patch("/api/claims/{id}", claimId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "summary":"Updated customer-facing summary",
                                  "priority":"urgent",
                                  "carrierDeadlineAt":"2026-06-02T10:00:00Z",
                                  "customerDeadlineAt":"2026-05-26T17:00:00Z",
                                  "estimatedAmount":199.99,
                                  "refundAmount":75.25,
                                  "reimbursementAmount":124.74,
                                  "currency":"eur",
                                  "classification":{"reason":"address_corrected"}
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").value("Updated customer-facing summary"))
                .andExpect(jsonPath("$.priority").value("urgent"))
                .andExpect(jsonPath("$.carrierDeadlineAt").value("2026-06-02T10:00:00Z"))
                .andExpect(jsonPath("$.customerDeadlineAt").value("2026-05-26T17:00:00Z"))
                .andExpect(jsonPath("$.estimatedAmount").value(199.99))
                .andExpect(jsonPath("$.refundAmount").value(75.25))
                .andExpect(jsonPath("$.reimbursementAmount").value(124.74))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.classification.reason").value("address_corrected"));

        mockMvc.perform(patch("/api/claims/{id}", claimId)
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"summary\":\"Tenant B overwrite attempt\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        Integer auditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = 'claim.updated'
                """, Integer.class, tenantA.tenantId(), UUID.fromString(claimId));
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    void patchRejectsInvalidAmountsWithoutChangingClaim() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claim-patch-invalid");
        String claimId = createClaim(tenant, "Patch invalid amount");

        mockMvc.perform(patch("/api/claims/{id}", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priority\":\"urgent\",\"estimatedAmount\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertThat(jdbcTemplate.queryForObject(
                "select priority from claim_cases where tenant_id=? and id=?", String.class,
                tenant.tenantId(), UUID.fromString(claimId))).isEqualTo("medium");
    }

    @Test
    void assignEndpointChangesOwnerAndRejectsCrossTenantOwner() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claim-assign-a");
        TenantRegistrationResult tenantB = registerTenant("claim-assign-b");
        String claimId = createClaim(tenantA, "Assign this case");
        UUID tenantAOwner = adminUserId(tenantA.tenantId());
        UUID tenantBOwner = adminUserId(tenantB.tenantId());

        mockMvc.perform(post("/api/claims/{id}/assign", claimId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerUserId\":\"%s\"}".formatted(tenantAOwner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerUserId").value(tenantAOwner.toString()));

        mockMvc.perform(post("/api/claims/{id}/assign", claimId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ownerUserId\":\"%s\"}".formatted(tenantBOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        Integer auditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = 'claim.assigned'
                """, Integer.class, tenantA.tenantId(), UUID.fromString(claimId));
        assertThat(auditCount).isEqualTo(1);
    }

    @Test
    void timelineCombinesClaimAuditAndShipmentEventsInTenantScope() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claim-timeline-a");
        TenantRegistrationResult tenantB = registerTenant("claim-timeline-b");
        String shipmentId = createShipmentAndEvent(tenantA);
        String claimId = createClaimForShipment(tenantA, shipmentId, "Timeline claim");

        mockMvc.perform(post("/api/claims/{id}/transition", claimId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"waiting_evidence\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/claims/{id}/timeline", claimId).header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].type").exists())
                .andExpect(jsonPath("$.events[?(@.type == 'shipment_event' && @.action == 'exception')]").exists())
                .andExpect(jsonPath("$.events[?(@.type == 'audit' && @.action == 'claim.created')]").exists())
                .andExpect(jsonPath("$.events[?(@.type == 'audit' && @.action == 'claim.transitioned')]").exists());

        mockMvc.perform(get("/api/claims/{id}/timeline", claimId).header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    private String createClaim(TenantRegistrationResult tenant, String summary) throws Exception {
        return createClaimForShipment(tenant, null, summary);
    }

    private String createClaimForShipment(TenantRegistrationResult tenant, String shipmentId, String summary) throws Exception {
        String shipmentLine = shipmentId == null ? "" : "\"shipmentId\":\"%s\",".formatted(shipmentId);
        String body = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {%s"caseType":"delivery_exception","summary":"%s"}
                                """.formatted(shipmentLine, summary)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).get("id").asText();
    }

    private String createShipmentAndEvent(TenantRegistrationResult tenant) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"TL-001","orderReference":"ORD-TL-001"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        mockMvc.perform(post("/api/shipments/{id}/events", shipmentId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceEventId":"timeline-1","status":"exception","occurredAt":"2026-05-19T10:00:00Z","payload":{"scan":"hub"}}
                                """))
                .andExpect(status().isCreated());
        return shipmentId;
    }
}
