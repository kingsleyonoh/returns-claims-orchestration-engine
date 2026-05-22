package com.klevar.claims.resolution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

class ResolutionActionApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void queuesAllResolutionActionTypesAndReturnsIdempotentDuplicateForTenant() throws Exception {
        TenantRegistrationResult tenant = registerTenant("resolution-actions-a");
        UUID claimId = createClaim(tenant.apiKey(), "RES-A-1");
        String[] actionTypes = {"refund", "reship", "reissue_label", "file_carrier_claim", "escalate_dispute",
                "close_no_action"};

        String firstBody = null;
        for (String actionType : actionTypes) {
            String response = mockMvc.perform(post("/api/claims/{id}/actions", claimId)
                            .header("X-API-Key", tenant.apiKey())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"actionType":"%s","idempotencyKey":"%s-key","payload":{"note":"queue me"}}
                                    """.formatted(actionType, actionType)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.actionType").value(actionType))
                    .andExpect(jsonPath("$.status").value("queued"))
                    .andExpect(jsonPath("$.payload.note").value("queue me"))
                    .andReturn()
                    .getResponse()
                    .getContentAsString();
            if (firstBody == null) {
                firstBody = response;
            }
        }

        String firstId = objectMapper.readTree(firstBody).get("id").asText();
        mockMvc.perform(post("/api/claims/{id}/actions", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"refund","idempotencyKey":"refund-key","payload":{"note":"different retry body"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstId))
                .andExpect(jsonPath("$.payload.note").value("queue me"));

        mockMvc.perform(get("/api/claims/{id}/actions", claimId).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimId").value(claimId.toString()))
                .andExpect(jsonPath("$.actions.length()").value(6));

        Integer rows = jdbcTemplate.queryForObject(
                "select count(*) from resolution_actions where tenant_id=? and case_id=?", Integer.class,
                tenant.tenantId(), claimId);
        assertThat(rows).isEqualTo(6);
    }

    @Test
    void rejectsIdempotencyKeyReuseForDifferentClaimOrAction() throws Exception {
        TenantRegistrationResult tenant = registerTenant("resolution-actions-conflict");
        UUID claimA = createClaim(tenant.apiKey(), "RES-CONFLICT-A");
        UUID claimB = createClaim(tenant.apiKey(), "RES-CONFLICT-B");

        String firstBody = mockMvc.perform(post("/api/claims/{id}/actions", claimA)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"refund","idempotencyKey":"shared-key","payload":{"claim":"a"}}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String firstId = objectMapper.readTree(firstBody).get("id").asText();

        mockMvc.perform(post("/api/claims/{id}/actions", claimB)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"refund","idempotencyKey":"shared-key","payload":{"claim":"b"}}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_CONFLICT"));

        mockMvc.perform(post("/api/claims/{id}/actions", claimA)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"reship","idempotencyKey":"shared-key","payload":{"claim":"a"}}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_CONFLICT"));

        mockMvc.perform(get("/api/claims/{id}/actions", claimA).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actions.length()").value(1))
                .andExpect(jsonPath("$.actions[0].id").value(firstId));
        mockMvc.perform(get("/api/claims/{id}/actions", claimB).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actions.length()").value(0));
    }

    @Test
    void rejectsInvalidAndCrossTenantResolutionActionRequests() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("resolution-actions-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("resolution-actions-invalid-b");
        UUID claimA = createClaim(tenantA.apiKey(), "RES-A-X");
        UUID claimB = createClaim(tenantB.apiKey(), "RES-B-X");

        mockMvc.perform(post("/api/claims/{id}/actions", claimA)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"pay_customer","idempotencyKey":"bad-action"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/claims/{id}/actions", claimB)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"refund","idempotencyKey":"cross-tenant"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/api/claims/{id}/actions", claimA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    private UUID createClaim(String apiKey, String trackingNumber) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"returned"}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"return_request","summary":"Resolve customer issue"}
                                """.formatted(shipmentId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }
}
