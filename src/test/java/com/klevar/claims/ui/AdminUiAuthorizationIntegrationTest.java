package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import jakarta.annotation.Resource;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantUserService;

class AdminUiAuthorizationIntegrationTest extends ApiIntegrationTestSupport {

    @Resource
    private TenantUserService tenantUserService;

    @Test
    void integrationSettingsContinuationIsProtectedAndRenders() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-ui");

        mockMvc.perform(get("/settings/integrations"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/settings/integrations").session(sessionFor(tenant, adminUserId(tenant.tenantId()))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Integration settings")))
                .andExpect(content().string(containsString("Delivery Gateway")))
                .andExpect(content().string(containsString("disabled by default")));
    }

    @Test
    void nonAdminSessionCannotMutateAdminSettings() throws Exception {
        TenantRegistrationResult tenant = registerTenant("authz-ui");
        UUID adminId = adminUserId(tenant.tenantId());
        UUID viewerId = createUser(tenant, "viewer", "viewer@authz-ui.example");
        MockHttpSession viewerSession = sessionFor(tenant, viewerId);

        mockMvc.perform(post("/settings/profile").session(viewerSession)
                        .param("displayName", "Compromised Tenant")
                        .param("timezone", "Europe/London")
                        .param("defaultCurrency", "GBP"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/settings/api-key/rotate").session(viewerSession))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/settings/users").session(viewerSession)
                        .param("email", "created-by-viewer@authz-ui.example")
                        .param("displayName", "Created By Viewer")
                        .param("role", "manager"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/settings/users/{id}", adminId).session(viewerSession)
                        .param("displayName", "Demoted Admin")
                        .param("role", "viewer")
                        .param("active", "true"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/settings/carriers").session(viewerSession)
                        .param("carrier", "manual")
                        .param("displayName", "Viewer Carrier")
                        .param("claimDeadlineDays", "14")
                        .param("evidenceRequirements", "{}")
                        .param("exportFormat", "csv"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/settings/carriers/{id}", defaultCarrierId(tenant.tenantId())).session(viewerSession)
                        .param("displayName", "Viewer Carrier Update")
                        .param("claimDeadlineDays", "90")
                        .param("evidenceRequirements", "{}")
                        .param("exportFormat", "json")
                        .param("enabled", "true"))
                .andExpect(status().isForbidden());

        assertThat(jdbcTemplate.queryForObject("select display_name from tenants where id=?", String.class, tenant.tenantId()))
                .isEqualTo("Sample authz-ui");
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from tenant_users where tenant_id=? and email='created-by-viewer@authz-ui.example'",
                Integer.class,
                tenant.tenantId())).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from carrier_accounts where tenant_id=? and display_name='Viewer Carrier'",
                Integer.class,
                tenant.tenantId())).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from carrier_accounts where tenant_id=? and display_name='Viewer Carrier Update'",
                Integer.class,
                tenant.tenantId())).isZero();
    }

    private UUID createUser(TenantRegistrationResult tenant, String role, String email) {
        return tenantUserService.create(
                TenantContext.session(tenant.tenantId(), tenant.slug(), tenant.displayName()),
                new TenantUserService.CreateTenantUserCommand(email, "Non Admin", role, null))
                .id();
    }

    private UUID defaultCarrierId(UUID tenantId) {
        return jdbcTemplate.queryForObject(
                "select id from carrier_accounts where tenant_id=? and carrier='manual' limit 1",
                UUID.class,
                tenantId);
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant, UUID userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, userId);
        return session;
    }
}
