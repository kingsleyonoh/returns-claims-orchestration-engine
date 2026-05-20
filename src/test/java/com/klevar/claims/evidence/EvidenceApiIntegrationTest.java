package com.klevar.claims.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class EvidenceApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void evidenceApiStoresFilesListsPolicyChecklistAndScoresCompletenessPerTenant() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("evidence-api-a");
        TenantRegistrationResult tenantB = registerTenant("evidence-api-b");
        UUID claimA = createDhlDeliveryExceptionClaim(tenantA.apiKey(), "DHL-EVID-A");
        UUID claimB = createDhlDeliveryExceptionClaim(tenantB.apiKey(), "DHL-EVID-B");
        String encoded = Base64.getEncoder().encodeToString("customer explained delay".getBytes(StandardCharsets.UTF_8));

        String createdBody = mockMvc.perform(post("/api/claims/{id}/evidence", claimA)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "evidenceType":"customer_message",
                                  "title":"Customer message transcript",
                                  "capturedAt":"2026-05-19T10:15:30Z",
                                  "payload":{"channel":"email"},
                                  "fileName":"customer-message.txt",
                                  "contentType":"text/plain",
                                  "contentBase64":"%s"
                                }
                                """.formatted(encoded)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.evidenceType").value("customer_message"))
                .andExpect(jsonPath("$.storageRef").isNotEmpty())
                .andExpect(jsonPath("$.contentHash").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String evidenceId = objectMapper.readTree(createdBody).get("id").asText();

        mockMvc.perform(post("/api/claims/{id}/evidence", claimB)
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceType":"tracking_history","title":"Tenant B tracking"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/claims/{id}/evidence", claimA).header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimId").value(claimA.toString()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(evidenceId))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes.length()").value(3))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[0]").value("tracking_history"))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[1]").value("customer_message"))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[2]").value("carrier_exception_notice"))
                .andExpect(jsonPath("$.checklist.items[1].attached").value(true))
                .andExpect(jsonPath("$.completeness.requiredCount").value(3))
                .andExpect(jsonPath("$.completeness.attachedRequiredCount").value(1))
                .andExpect(jsonPath("$.completeness.score").value(33));

        mockMvc.perform(get("/api/evidence/{id}", evidenceId).header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(evidenceId))
                .andExpect(jsonPath("$.caseId").value(claimA.toString()))
                .andExpect(jsonPath("$.payload.channel").value("email"))
                .andExpect(jsonPath("$.file.fileName").value("customer-message.txt"))
                .andExpect(jsonPath("$.file.contentType").value("text/plain"))
                .andExpect(jsonPath("$.file.storageProvider").value("local"));

        mockMvc.perform(get("/api/evidence/{id}", evidenceId).header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    @Test
    void evidenceApiRejectsUnauthenticatedInvalidAndCrossTenantRequests() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("evidence-api-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("evidence-api-invalid-b");
        UUID claimA = createDhlDeliveryExceptionClaim(tenantA.apiKey(), "DHL-EVID-INVALID-A");
        UUID claimB = createDhlDeliveryExceptionClaim(tenantB.apiKey(), "DHL-EVID-INVALID-B");

        mockMvc.perform(get("/api/claims/{id}/evidence", claimA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/claims/{id}/evidence", claimA)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceType":" ","title":" "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/claims/{id}/evidence", claimB)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceType":"tracking_history","title":"Cross tenant"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    @Test
    void evidenceApiRejectsClientSuppliedReservedFileMetadata() throws Exception {
        TenantRegistrationResult tenant = registerTenant("evidence-api-spoof-file");
        UUID claim = createDeliveryExceptionClaim(tenant.apiKey(), "dhl", "DHL-EVID-SPOOF");

        mockMvc.perform(post("/api/claims/{id}/evidence", claim)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "evidenceType":"customer_message",
                                  "title":"Spoofed file descriptor",
                                  "payload":{
                                    "_file":{
                                      "fileName":"fake.pdf",
                                      "contentType":"application/pdf",
                                      "storageProvider":"local",
                                      "storageBucket":"evidence",
                                      "storageKey":"other-tenant/fake.pdf",
                                      "byteSize":123
                                    }
                                  }
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void evidenceApiRejectsOversizedFileContentBeforeStorage() throws Exception {
        TenantRegistrationResult tenant = registerTenant("evidence-api-oversize");
        UUID claim = createDeliveryExceptionClaim(tenant.apiKey(), "dhl", "DHL-EVID-OVERSIZE");
        String oversized = Base64.getEncoder().encodeToString(new byte[(5 * 1024 * 1024) + 1]);

        mockMvc.perform(post("/api/claims/{id}/evidence", claim)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "evidenceType":"customer_message",
                                  "title":"Oversized upload",
                                  "fileName":"oversized.txt",
                                  "contentType":"text/plain",
                                  "contentBase64":"%s"
                                }
                                """.formatted(oversized)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void evidenceApiRejectsUnsupportedFileContentTypes() throws Exception {
        TenantRegistrationResult tenant = registerTenant("evidence-api-unsupported-type");
        UUID claim = createDeliveryExceptionClaim(tenant.apiKey(), "dhl", "DHL-EVID-TYPE");
        String encoded = Base64.getEncoder().encodeToString("binary".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(post("/api/claims/{id}/evidence", claim)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "evidenceType":"customer_message",
                                  "title":"Unsupported file type",
                                  "fileName":"payload.exe",
                                  "contentType":"application/x-msdownload",
                                  "contentBase64":"%s"
                                }
                                """.formatted(encoded)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void dpdEvidenceChecklistUsesCarrierPolicyRegistryInsteadOfFallback() throws Exception {
        TenantRegistrationResult tenant = registerTenant("evidence-api-dpd-policy");
        UUID claim = createDeliveryExceptionClaim(tenant.apiKey(), "dpd", "DPD-EVID-POLICY");

        mockMvc.perform(get("/api/claims/{id}/evidence", claim).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes.length()").value(3))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[0]").value("tracking_history"))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[1]").value("customer_message"))
                .andExpect(jsonPath("$.checklist.requiredEvidenceTypes[2]").value("carrier_exception_notice"))
                .andExpect(jsonPath("$.completeness.requiredCount").value(3));
    }

    private UUID createDhlDeliveryExceptionClaim(String apiKey, String trackingNumber) throws Exception {
        return createDeliveryExceptionClaim(apiKey, "dhl", trackingNumber);
    }

    private UUID createDeliveryExceptionClaim(String apiKey, String carrier, String trackingNumber) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"%s","trackingNumber":"%s","currentStatus":"exception"}
                                """.formatted(carrier, trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"delivery_exception","summary":"Collect carrier evidence"}
                                """.formatted(shipmentId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }
}
