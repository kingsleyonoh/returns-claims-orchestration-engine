package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ManualClaimIntakeUiIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void newClaimFormCreatesMissingShipmentAndAssignedClaimForSessionTenant() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("manual-claim-a");
        TenantRegistrationResult tenantB = registerTenant("manual-claim-b");
        UUID ownerA = adminUserId(tenantA.tenantId());

        mockMvc.perform(get("/claims/new").session(sessionFor(tenantA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("New claim")))
                .andExpect(content().string(containsString("Tracking number")))
                .andExpect(content().string(containsString("Customer summary")));

        mockMvc.perform(post("/claims/new").session(sessionFor(tenantA))
                        .param("carrier", "dhl")
                        .param("trackingNumber", "MANUAL-TRACK-001")
                        .param("orderReference", "ORDER-001")
                        .param("caseType", "delivery_exception")
                        .param("summary", "Customer reported a delivery exception")
                        .param("priority", "high")
                        .param("ownerUserId", ownerA.toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/claims/*"));

        UUID shipmentId = jdbcTemplate.queryForObject("""
                select id from shipments
                where tenant_id=? and carrier='dhl' and tracking_number='MANUAL-TRACK-001'
                """, UUID.class, tenantA.tenantId());
        assertThat(shipmentId).isNotNull();
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from claim_cases
                where tenant_id=? and shipment_id=? and owner_user_id=? and priority='high'
                """, Integer.class, tenantA.tenantId(), shipmentId, ownerA)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from shipments where tenant_id=?", Integer.class,
                tenantB.tenantId())).isZero();
    }

    @Test
    void newClaimFormRejectsMissingRequiredFieldsWithoutCreatingRows() throws Exception {
        TenantRegistrationResult tenant = registerTenant("manual-claim-invalid");

        mockMvc.perform(post("/claims/new").session(sessionFor(tenant))
                        .param("carrier", "dhl")
                        .param("trackingNumber", "")
                        .param("caseType", "delivery_exception")
                        .param("summary", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Claim could not be created")))
                .andExpect(content().string(containsString("trackingNumber")));

        assertThat(jdbcTemplate.queryForObject("select count(*) from shipments where tenant_id=?", Integer.class,
                tenant.tenantId())).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from claim_cases where tenant_id=?", Integer.class,
                tenant.tenantId())).isZero();
    }

    @Test
    void newClaimFormRequiresAuthenticatedSession() throws Exception {
        mockMvc.perform(get("/claims/new"))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
