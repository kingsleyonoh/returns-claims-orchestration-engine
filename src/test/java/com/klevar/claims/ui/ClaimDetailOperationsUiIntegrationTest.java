package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimDetailOperationsUiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void claimDetailRendersOperationalPanelsAndAcceptsEvidenceActionExportForms() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claim-detail-ops");
        UUID claimId = createReturnClaim(tenant.apiKey(), "OPS-DETAIL-1", "UI claim detail operations");

        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Evidence Checklist")))
                .andExpect(content().string(containsString("Completeness: 0%")))
                .andExpect(content().string(containsString("tracking_history")))
                .andExpect(content().string(containsString("Attach evidence")))
                .andExpect(content().string(containsString("Action Queue")))
                .andExpect(content().string(containsString("Queue action")))
                .andExpect(content().string(containsString("Carrier Exports")))
                .andExpect(content().string(containsString("Generate export")))
                .andExpect(content().string(containsString("Audit Log")));

        MockMultipartFile file = new MockMultipartFile("file", "message.txt", "text/plain",
                "customer transcript".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/claims/{id}/evidence", claimId).file(file).session(sessionFor(tenant))
                        .param("evidenceType", "tracking_history")
                        .param("title", "Customer transcript")
                        .param("payload", "{\"channel\":\"email\"}"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/claims/*"));

        mockMvc.perform(post("/claims/{id}/actions", claimId).session(sessionFor(tenant))
                        .param("actionType", "file_carrier_claim")
                        .param("idempotencyKey", "ui-claim-detail-action")
                        .param("payload", "{\"note\":\"prepare packet\"}"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/claims/*"));

        mockMvc.perform(post("/claims/{id}/exports", claimId).session(sessionFor(tenant))
                        .param("format", "json"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/claims/*"));

        UUID exportId = jdbcTemplate.queryForObject("select id from carrier_exports where tenant_id=? and case_id=?",
                UUID.class, tenant.tenantId(), claimId);
        mockMvc.perform(post("/exports/{id}/status", exportId).session(sessionFor(tenant))
                        .param("status", "submitted"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/exports*"));

        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Completeness: 33%")))
                .andExpect(content().string(containsString("Customer transcript")))
                .andExpect(content().string(containsString("file_carrier_claim")))
                .andExpect(content().string(containsString("json")))
                .andExpect(content().string(containsString("submitted")));
    }

    @Test
    void claimDetailRejectsInvalidActionFormWithoutCreatingQueueRows() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claim-detail-invalid-action");
        UUID claimId = createReturnClaim(tenant.apiKey(), "OPS-INVALID-1", "Invalid action guard");

        mockMvc.perform(post("/claims/{id}/actions", claimId).session(sessionFor(tenant))
                        .param("actionType", "pay_customer")
                        .param("idempotencyKey", "bad-ui-action"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Action could not be queued")));

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from resolution_actions where tenant_id=? and case_id=?", Integer.class,
                tenant.tenantId(), claimId)).isZero();
    }

    @Test
    void exportCenterListsGeneratedPacketsAndSubmissionStatusForSessionTenantOnly() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("export-center-a");
        TenantRegistrationResult tenantB = registerTenant("export-center-b");
        UUID claimA = createReturnClaim(tenantA.apiKey(), "EXPORT-CENTER-A", "Export center visible");
        UUID claimB = createReturnClaim(tenantB.apiKey(), "EXPORT-CENTER-B", "Export center hidden");
        generateExport(tenantA.apiKey(), claimA, "csv");
        generateExport(tenantB.apiKey(), claimB, "json");
        UUID exportA = jdbcTemplate.queryForObject("select id from carrier_exports where tenant_id=? and case_id=?",
                UUID.class, tenantA.tenantId(), claimA);

        mockMvc.perform(post("/exports/{id}/status", exportA).session(sessionFor(tenantA))
                        .param("status", "submitted"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(get("/exports").session(sessionFor(tenantA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Export Center")))
                .andExpect(content().string(containsString("Generated carrier packets")))
                .andExpect(content().string(containsString("EXPORT-CENTER-A")))
                .andExpect(content().string(containsString("Export center visible")))
                .andExpect(content().string(containsString("submitted")))
                .andExpect(content().string(not(containsString("EXPORT-CENTER-B"))))
                .andExpect(content().string(not(containsString("Export center hidden"))));
    }

    @Test
    void exportCenterRejectsCrossTenantStatusUpdate() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("export-center-owner");
        TenantRegistrationResult tenantB = registerTenant("export-center-intruder");
        UUID claimA = createReturnClaim(tenantA.apiKey(), "EXPORT-CENTER-X", "Hidden export");
        generateExport(tenantA.apiKey(), claimA, "csv");
        UUID exportA = jdbcTemplate.queryForObject("select id from carrier_exports where tenant_id=? and case_id=?",
                UUID.class, tenantA.tenantId(), claimA);

        mockMvc.perform(post("/exports/{id}/status", exportA).session(sessionFor(tenantB))
                        .param("status", "submitted"))
                .andExpect(status().isNotFound());

        assertThat(jdbcTemplate.queryForObject("select status from carrier_exports where tenant_id=? and id=?",
                String.class, tenantA.tenantId(), exportA)).isEqualTo("generated");
    }

    private UUID createReturnClaim(String apiKey, String trackingNumber, String summary) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"returned","orderReference":"ORDER-%s"}
                                """.formatted(trackingNumber, trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"return_request","summary":"%s","classification":{"reason":"customer return"}}
                                """.formatted(shipmentId, summary)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }

    private void generateExport(String apiKey, UUID claimId, String format) throws Exception {
        mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"%s"}
                                """.formatted(format)))
                .andExpect(status().isCreated());
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
