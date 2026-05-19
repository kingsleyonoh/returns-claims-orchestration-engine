package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class AdminUiIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void registerFormCreatesTenantSessionAndDefaultCarrierPolicies() throws Exception {
        mockMvc.perform(post("/register")
                        .param("slug", "Atlas-UI")
                        .param("displayName", "Atlas Returns GmbH")
                        .param("legalName", "Atlas Returns GmbH Legal")
                        .param("adminEmail", "Ops@Atlas.example")
                        .param("adminDisplayName", "Ops Admin")
                        .param("timezone", "Europe/Berlin")
                        .param("defaultCurrency", "EUR"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tenant registered")))
                .andExpect(content().string(containsString("rce_")))
                .andExpect(content().string(containsString("/settings/integrations")));

        assertThat(jdbcTemplate.queryForObject("select slug from tenants", String.class)).isEqualTo("atlas-ui");
        assertThat(jdbcTemplate.queryForObject("select count(*) from carrier_accounts", Integer.class)).isEqualTo(4);
        assertThat(jdbcTemplate.queryForList("select carrier from carrier_accounts order by carrier", String.class))
                .containsExactly("dhl", "dpd", "gls", "manual");
    }

    @Test
    void registerFormRejectsInvalidInputWithoutCreatingTenant() throws Exception {
        mockMvc.perform(post("/register")
                        .param("slug", "")
                        .param("displayName", "")
                        .param("adminEmail", "not-email")
                        .param("adminDisplayName", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Registration could not be completed")))
                .andExpect(content().string(containsString("Admin email must be valid")));

        assertThat(jdbcTemplate.queryForObject("select count(*) from tenants", Integer.class)).isZero();
    }

    @Test
    void tenantSettingsRequireSessionAndUpdateTenantProfileWithoutLeakingApiKey() throws Exception {
        TenantRegistrationResult tenant = registerTenant("settings-a");
        MockHttpSession session = sessionFor(tenant);

        mockMvc.perform(get("/settings"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/settings").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tenant settings")))
                .andExpect(content().string(containsString("Sample settings-a")))
                .andExpect(content().string(not(containsString(tenant.apiKey()))));

        mockMvc.perform(post("/settings/profile").session(session)
                        .param("displayName", "Updated Settings Tenant")
                        .param("legalName", "Updated Legal Name")
                        .param("timezone", "Europe/Paris")
                        .param("defaultCurrency", "EUR"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings"));

        assertThat(jdbcTemplate.queryForObject("select display_name from tenants where id=?", String.class, tenant.tenantId()))
                .isEqualTo("Updated Settings Tenant");
    }

    @Test
    void userManagementShowsTenantScopedUsersAndCreatesRolesThroughUi() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("users-a");
        TenantRegistrationResult tenantB = registerTenant("users-b");
        MockHttpSession sessionA = sessionFor(tenantA);

        mockMvc.perform(get("/settings/users").session(sessionA))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("User management")))
                .andExpect(content().string(containsString("admin@users-a.example")))
                .andExpect(content().string(not(containsString("admin@users-b.example"))))
                .andExpect(content().string(containsString("value=\"manager\"")));

        mockMvc.perform(post("/settings/users").session(sessionA)
                        .param("email", "Manager@Users-A.example")
                        .param("displayName", "Returns Manager")
                        .param("role", "manager"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings/users"));

        assertThat(jdbcTemplate.queryForObject(
                "select role from tenant_users where tenant_id=? and email='manager@users-a.example'",
                String.class,
                tenantA.tenantId())).isEqualTo("manager");
        assertThat(jdbcTemplate.queryForObject("select count(*) from tenant_users where tenant_id=?", Integer.class,
                tenantB.tenantId())).isEqualTo(1);
    }

    @Test
    void userManagementRejectsInvalidRoleWithoutCreatingUser() throws Exception {
        TenantRegistrationResult tenant = registerTenant("users-invalid");

        mockMvc.perform(post("/settings/users").session(sessionFor(tenant))
                        .param("email", "bad-role@users-invalid.example")
                        .param("displayName", "Bad Role")
                        .param("role", "owner"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("User could not be created")))
                .andExpect(content().string(containsString("role")));

        assertThat(jdbcTemplate.queryForObject("select count(*) from tenant_users where tenant_id=?", Integer.class,
                tenant.tenantId())).isEqualTo(1);
    }

    @Test
    void carrierSettingsShowSeededPoliciesAndCreateTenantScopedAccounts() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("carriers-a");
        TenantRegistrationResult tenantB = registerTenant("carriers-b");

        mockMvc.perform(get("/settings/carriers").session(sessionFor(tenantA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Carrier accounts")))
                .andExpect(content().string(containsString("DHL default policy")))
                .andExpect(content().string(containsString("Manual carrier default policy")))
                .andExpect(content().string(not(containsString("Tenant B Custom"))));

        jdbcTemplate.update("insert into carrier_accounts (tenant_id, carrier, display_name, claim_deadline_days, evidence_requirements, export_format, created_at, updated_at) values (?, 'dhl', 'Tenant B Custom', 10, '{}'::jsonb, 'csv', now(), now())",
                tenantB.tenantId());

        mockMvc.perform(post("/settings/carriers").session(sessionFor(tenantA))
                        .param("carrier", "dhl")
                        .param("displayName", "DHL Escalations")
                        .param("claimsPortalUrl", "https://claims.dhl.example")
                        .param("claimDeadlineDays", "30")
                        .param("evidenceRequirements", "{\"invoice\":true}")
                        .param("exportFormat", "json")
                        .param("enabled", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings/carriers"));

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from carrier_accounts where tenant_id=? and display_name='DHL Escalations'",
                Integer.class,
                tenantA.tenantId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from carrier_accounts where tenant_id=? and display_name='Tenant B Custom'",
                Integer.class,
                tenantA.tenantId())).isZero();
    }

    @Test
    void carrierSettingsRejectInvalidEvidenceJsonWithoutCreatingAccount() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carriers-invalid");
        int before = jdbcTemplate.queryForObject("select count(*) from carrier_accounts where tenant_id=?", Integer.class,
                tenant.tenantId());

        mockMvc.perform(post("/settings/carriers").session(sessionFor(tenant))
                        .param("carrier", "manual")
                        .param("displayName", "Bad JSON")
                        .param("claimDeadlineDays", "14")
                        .param("evidenceRequirements", "not-json")
                        .param("exportFormat", "csv"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Carrier account could not be saved")))
                .andExpect(content().string(containsString("evidenceRequirements")));

        assertThat(jdbcTemplate.queryForObject("select count(*) from carrier_accounts where tenant_id=?", Integer.class,
                tenant.tenantId())).isEqualTo(before);
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
