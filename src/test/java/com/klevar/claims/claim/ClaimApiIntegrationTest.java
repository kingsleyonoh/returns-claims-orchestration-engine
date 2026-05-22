package com.klevar.claims.claim;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void claimsApiCreatesListsAndFetchesOwnedClaimsWithAssignmentDeadlinesAndAmounts() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claims-api-a");
        TenantRegistrationResult tenantB = registerTenant("claims-api-b");
        UUID ownerA = adminUserId(tenantA.tenantId());

        String createdBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "caseType": "delivery_exception",
                                  "summary": "Parcel stuck after exception scan",
                                  "priority": "HIGH",
                                  "ownerUserId": "%s",
                                  "carrierDeadlineAt": "2026-06-01T10:00:00Z",
                                  "customerDeadlineAt": "2026-05-25T17:00:00Z",
                                  "estimatedAmount": 129.99,
                                  "refundAmount": 49.50,
                                  "reimbursementAmount": 80.49,
                                  "currency": "eur",
                                  "classification": {"reason":"damaged_label"}
                                }
                                """.formatted(ownerA)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.claimNumber").isNotEmpty())
                .andExpect(jsonPath("$.caseType").value("delivery_exception"))
                .andExpect(jsonPath("$.status").value("intake"))
                .andExpect(jsonPath("$.priority").value("high"))
                .andExpect(jsonPath("$.ownerUserId").value(ownerA.toString()))
                .andExpect(jsonPath("$.carrierDeadlineAt").value("2026-06-01T10:00:00Z"))
                .andExpect(jsonPath("$.customerDeadlineAt").value("2026-05-25T17:00:00Z"))
                .andExpect(jsonPath("$.estimatedAmount").value(129.99))
                .andExpect(jsonPath("$.refundAmount").value(49.50))
                .andExpect(jsonPath("$.reimbursementAmount").value(80.49))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.classification.reason").value("damaged_label"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String claimId = objectMapper.readTree(createdBody).get("id").asText();
        String claimNumber = objectMapper.readTree(createdBody).get("claimNumber").asText();

        mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"caseType":"delivery_exception","summary":"Tenant B case"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/claims").header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claims.length()").value(1))
                .andExpect(jsonPath("$.claims[0].id").value(claimId))
                .andExpect(jsonPath("$.claims[0].claimNumber").value(claimNumber));

        mockMvc.perform(get("/api/claims/{id}", claimId).header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(claimId))
                .andExpect(jsonPath("$.summary").value("Parcel stuck after exception scan"));

        mockMvc.perform(get("/api/claims/{id}", claimId).header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    @Test
    void claimsApiRejectsUnauthenticatedInvalidAmountsAndCrossTenantOwner() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claims-api-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("claims-api-invalid-b");
        UUID tenantBOwner = adminUserId(tenantB.tenantId());

        mockMvc.perform(get("/api/claims"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"caseType":"lost_parcel","summary":"","estimatedAmount":-1.00}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"caseType":"lost_parcel","summary":"Cross tenant owner","ownerUserId":"%s"}
                                """.formatted(tenantBOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    @Test
    void claimsApiTransitionsStatusWithRulesAndAuditHistory() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claims-api-transition");
        String createdBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"caseType":"delivery_exception","summary":"Transition this case"}
                                """))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID claimId = UUID.fromString(objectMapper.readTree(createdBody).get("id").asText());

        mockMvc.perform(post("/api/claims/{id}/transition", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"waiting_evidence"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("waiting_evidence"));

        mockMvc.perform(post("/api/claims/{id}/transition", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"approved"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        String statusValue = jdbcTemplate.queryForObject(
                "select status from claim_cases where tenant_id = ? and id = ?", String.class, tenant.tenantId(), claimId);
        assertThat(statusValue).isEqualTo("waiting_evidence");
        Integer auditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = 'claim.transitioned'
                """, Integer.class, tenant.tenantId(), claimId);
        assertThat(auditCount).isEqualTo(1);

        Integer rejectedAuditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ?
                  and action = 'claim.transition.rejected'
                """, Integer.class, tenant.tenantId(), claimId);
        assertThat(rejectedAuditCount).isEqualTo(1);
        String rejectedAfterState = jdbcTemplate.queryForObject("""
                select after_state::text from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ?
                  and action = 'claim.transition.rejected'
                """, String.class, tenant.tenantId(), claimId);
        assertThat(rejectedAfterState).contains("attemptedStatus", "approved", "currentStatus", "waiting_evidence");
    }

    @Test
    void claimCreationWritesAuditHistoryForCreatedClaimBusinessFields() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claims-api-audit");
        UUID ownerId = adminUserId(tenant.tenantId());

        String createdBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "caseType":"customer_refund",
                                  "summary":"Refund customer while carrier review proceeds",
                                  "priority":"urgent",
                                  "ownerUserId":"%s",
                                  "customerDeadlineAt":"2026-05-20T12:00:00Z",
                                  "refundAmount":25.00,
                                  "currency":"GBP",
                                  "classification":{"reason":"customer_request"}
                                }
                                """.formatted(ownerId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        UUID claimId = UUID.fromString(objectMapper.readTree(createdBody).get("id").asText());

        Integer auditCount = jdbcTemplate.queryForObject("""
                select count(*) from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = 'claim.created'
                """, Integer.class, tenant.tenantId(), claimId);
        assertThat(auditCount).isEqualTo(1);

        String afterState = jdbcTemplate.queryForObject("""
                select after_state::text from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ? and action = 'claim.created'
                """, String.class, tenant.tenantId(), claimId);
        assertThat(afterState)
                .contains("customer_refund", "urgent", "25.00", "2026-05-20T12:00:00Z")
                .contains("ownerUserId", ownerId.toString(), "classification", "customer_request", "shipmentId");
    }
}
