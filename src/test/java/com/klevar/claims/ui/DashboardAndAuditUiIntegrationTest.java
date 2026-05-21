package com.klevar.claims.ui;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class DashboardAndAuditUiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void dashboardShowsTenantScopedCaseCountsDeadlineRiskCarrierWorkloadAndResolutionTime() throws Exception {
        TenantRegistrationResult tenant = registerTenant("dashboard-visible");
        TenantRegistrationResult otherTenant = registerTenant("dashboard-hidden");
        Instant now = Instant.now();
        UUID overdue = createClaim(tenant.apiKey(), "dhl", "DASH-VISIBLE-OVERDUE",
                "Dashboard visible overdue", now.minus(2, ChronoUnit.HOURS), null);
        UUID dueSoon = createClaim(tenant.apiKey(), "dpd", "DASH-VISIBLE-SOON",
                "Dashboard visible due soon", null, now.plus(12, ChronoUnit.HOURS));
        UUID resolved = createClaim(tenant.apiKey(), "dhl", "DASH-VISIBLE-RESOLVED",
                "Dashboard visible resolved", null, null);
        transition(tenant.apiKey(), dueSoon, "in_review");
        transition(tenant.apiKey(), resolved, "in_review");
        transition(tenant.apiKey(), resolved, "resolved");
        jdbcTemplate.update("""
                update claim_cases set created_at = ?, updated_at = ? where tenant_id = ? and id = ?
                """, java.sql.Timestamp.from(now.minus(4, ChronoUnit.HOURS)), java.sql.Timestamp.from(now),
                tenant.tenantId(), resolved);
        createClaim(otherTenant.apiKey(), "gls", "DASH-HIDDEN-1", "Hidden tenant dashboard case",
                now.minus(1, ChronoUnit.DAYS), null);

        mockMvc.perform(get("/app/dashboard").session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dashboard")))
                .andExpect(content().string(containsString("Open cases")))
                .andExpect(content().string(containsString(">2</dd>")))
                .andExpect(content().string(containsString("Resolved/closed cases")))
                .andExpect(content().string(containsString(">1</dd>")))
                .andExpect(content().string(containsString("Overdue")))
                .andExpect(content().string(containsString("Due within 24h")))
                .andExpect(content().string(containsString("dhl")))
                .andExpect(content().string(containsString("dpd")))
                .andExpect(content().string(containsString("Average resolution time")))
                .andExpect(content().string(containsString("4.0h")))
                .andExpect(content().string(not(containsString("gls"))))
                .andExpect(content().string(not(containsString("Hidden tenant dashboard case"))));
    }

    @Test
    void dashboardRequiresAuthenticatedSession() throws Exception {
        mockMvc.perform(get("/app/dashboard"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void auditViewerShowsOnlyRequestedEntityHistoryForSessionTenant() throws Exception {
        TenantRegistrationResult tenant = registerTenant("audit-visible");
        TenantRegistrationResult otherTenant = registerTenant("audit-hidden");
        UUID claim = createClaim(tenant.apiKey(), "dhl", "AUDIT-VISIBLE-1", "Audit visible summary", null, null);
        UUID otherClaim = createClaim(otherTenant.apiKey(), "dhl", "AUDIT-HIDDEN-1", "Audit hidden summary", null, null);

        mockMvc.perform(get("/settings/audit-log")
                        .param("entityType", "claim_case")
                        .param("entityId", claim.toString())
                        .session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Audit log viewer")))
                .andExpect(content().string(containsString("claim_case")))
                .andExpect(content().string(containsString("claim.created")))
                .andExpect(content().string(containsString("Audit visible summary")))
                .andExpect(content().string(not(containsString("Audit hidden summary"))));

        mockMvc.perform(get("/settings/audit-log")
                        .param("entityType", "claim_case")
                        .param("entityId", otherClaim.toString())
                        .session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("0 audit entries")))
                .andExpect(content().string(not(containsString("Audit hidden summary"))));
    }

    @Test
    void auditViewerRejectsInvalidEntityIdWithoutRunningUnscopedQuery() throws Exception {
        TenantRegistrationResult tenant = registerTenant("audit-invalid");
        createClaim(tenant.apiKey(), "dhl", "AUDIT-INVALID-1", "Audit invalid hidden summary", null, null);

        mockMvc.perform(get("/settings/audit-log")
                        .param("entityType", "claim_case")
                        .param("entityId", "not-a-uuid")
                        .session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Entity ID must be a valid UUID")))
                .andExpect(content().string(not(containsString("Audit invalid hidden summary"))));
    }

    private UUID createClaim(String apiKey, String carrier, String trackingNumber, String summary,
            Instant carrierDeadlineAt, Instant customerDeadlineAt) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"%s","trackingNumber":"%s","currentStatus":"returned"}
                                """.formatted(carrier, trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"delivery_exception","summary":"%s",%s%s"classification":{"reason":"dashboard"}}
                                """.formatted(shipmentId, summary, deadlineJson("carrierDeadlineAt", carrierDeadlineAt),
                                deadlineJson("customerDeadlineAt", customerDeadlineAt))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }

    private void transition(String apiKey, UUID claimId, String status) throws Exception {
        mockMvc.perform(post("/api/claims/{id}/transition", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"%s","resolutionSummary":"dashboard smoke"}
                                """.formatted(status)))
                .andExpect(status().isOk());
    }

    private static String deadlineJson(String field, Instant value) {
        return value == null ? "" : "\"" + field + "\":\"" + value + "\",";
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
