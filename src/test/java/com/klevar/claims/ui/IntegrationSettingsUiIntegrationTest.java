package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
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

class IntegrationSettingsUiIntegrationTest extends ApiIntegrationTestSupport {

    @Resource
    private TenantUserService tenantUserService;

    @Test
    void integrationSettingsScreenShowsTenantScopedControlsAndPolicyThresholds() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("integrations-screen-a");
        TenantRegistrationResult tenantB = registerTenant("integrations-screen-b");
        jdbcTemplate.update("""
                insert into integration_settings (tenant_id, integration_name, enabled, config, created_at, updated_at)
                values (?, 'delivery-gateway', true, '{"mode":"tenant-b-only"}'::jsonb, now(), now())
                """, tenantB.tenantId());

        mockMvc.perform(get("/settings/integrations").session(sessionFor(tenantA, adminUserId(tenantA.tenantId()))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Integration settings")))
                .andExpect(content().string(containsString("Delivery Gateway")))
                .andExpect(content().string(containsString("name=\"enabled\"")))
                .andExpect(content().string(containsString("Test connection")))
                .andExpect(content().string(containsString("Policy thresholds")))
                .andExpect(content().string(containsString("Failed-attempt escalation threshold")))
                .andExpect(content().string(not(containsString("tenant-b-only"))));
    }

    @Test
    void nonAdminCannotReadIntegrationSettings() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-read-authz");
        UUID viewerId = createUser(tenant, "viewer", "viewer@integrations-read-authz.example");

        mockMvc.perform(get("/settings/integrations").session(sessionFor(tenant, viewerId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void integrationSettingsFormsIncludeCsrfToken() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-csrf-token");

        mockMvc.perform(get("/settings/integrations").session(sessionFor(tenant, adminUserId(tenant.tenantId()))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void integrationSettingsPostWithoutCsrfIsRejected() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-csrf-reject");

        mockMvc.perform(post("/settings/integrations/{name}", "delivery-gateway")
                        .session(sessionFor(tenant, adminUserId(tenant.tenantId())))
                        .param("enabled", "true")
                        .param("config", "{\"mode\":\"rest\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanToggleIntegrationAndRunConnectionTestThroughUi() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-toggle");
        MockHttpSession session = sessionFor(tenant, adminUserId(tenant.tenantId()));

        mockMvc.perform(post("/settings/integrations/{name}", "delivery-gateway").session(session).with(csrf())
                        .param("enabled", "true")
                        .param("config", "{\"mode\":\"rest\"}"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings/integrations"));

        assertThat(jdbcTemplate.queryForObject("""
                select enabled from integration_settings
                where tenant_id = ? and integration_name = 'delivery-gateway'
                """, Boolean.class, tenant.tenantId())).isTrue();
        assertThat(jdbcTemplate.queryForObject("""
                select config->>'mode' from integration_settings
                where tenant_id = ? and integration_name = 'delivery-gateway'
                """, String.class, tenant.tenantId())).isEqualTo("rest");

        mockMvc.perform(post("/settings/integrations/{name}/test", "delivery-gateway").session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Delivery Gateway connection test")))
                .andExpect(content().string(containsString("Runtime integration is disabled")));
    }

    @Test
    void invalidIntegrationConfigIsRejectedWithoutCreatingSetting() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-invalid-ui");

        MockHttpSession session = sessionFor(tenant, adminUserId(tenant.tenantId()));

        mockMvc.perform(post("/settings/integrations/{name}", "notification-hub")
                        .session(session).with(csrf())
                        .param("enabled", "true")
                        .param("config", "not-json"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Integration settings could not be saved")))
                .andExpect(content().string(containsString("config must be valid JSON")));

        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from integration_settings
                where tenant_id = ? and integration_name = 'notification-hub'
                """, Integer.class, tenant.tenantId())).isZero();
    }

    @Test
    void policyThresholdEditorSavesTenantScopedPositiveThresholds() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("policy-threshold-a");
        TenantRegistrationResult tenantB = registerTenant("policy-threshold-b");

        MockHttpSession session = sessionFor(tenantA, adminUserId(tenantA.tenantId()));

        mockMvc.perform(post("/settings/integrations/policy-thresholds")
                        .session(session).with(csrf())
                        .param("autoCaseCreationWindowHours", "12")
                        .param("failedAttemptEscalationThreshold", "3")
                        .param("carrierDeadlineWarningHours", "48")
                        .param("staleCaseEscalationHours", "96"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/settings/integrations"));

        assertThat(thresholdValue(tenantA.tenantId(), "failedAttemptEscalationThreshold")).isEqualTo("3");
        assertThat(thresholdValue(tenantA.tenantId(), "carrierDeadlineWarningHours")).isEqualTo("48");
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from integration_settings
                where tenant_id = ? and integration_name = 'policy-thresholds'
                """, Integer.class, tenantB.tenantId())).isZero();
    }

    @Test
    void policyThresholdEditorRejectsNonPositiveValuesWithoutSaving() throws Exception {
        TenantRegistrationResult tenant = registerTenant("policy-threshold-invalid");

        MockHttpSession session = sessionFor(tenant, adminUserId(tenant.tenantId()));

        mockMvc.perform(post("/settings/integrations/policy-thresholds")
                        .session(session).with(csrf())
                        .param("autoCaseCreationWindowHours", "0")
                        .param("failedAttemptEscalationThreshold", "-1")
                        .param("carrierDeadlineWarningHours", "24")
                        .param("staleCaseEscalationHours", "72"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Policy thresholds could not be saved")))
                .andExpect(content().string(containsString("must be positive")));

        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from integration_settings
                where tenant_id = ? and integration_name = 'policy-thresholds'
                """, Integer.class, tenant.tenantId())).isZero();
    }

    @Test
    void nonAdminCannotMutateIntegrationSettingsOrPolicyThresholds() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-authz-ui");
        UUID viewerId = createUser(tenant, "viewer", "viewer@integrations-authz-ui.example");
        MockHttpSession viewerSession = sessionFor(tenant, viewerId);

        mockMvc.perform(post("/settings/integrations/{name}", "workflow-engine").session(viewerSession).with(csrf())
                        .param("enabled", "true")
                        .param("config", "{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/settings/integrations/{name}/test", "workflow-engine").session(viewerSession).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/settings/integrations/policy-thresholds").session(viewerSession).with(csrf())
                        .param("autoCaseCreationWindowHours", "12")
                        .param("failedAttemptEscalationThreshold", "3")
                        .param("carrierDeadlineWarningHours", "48")
                        .param("staleCaseEscalationHours", "96"))
                .andExpect(status().isForbidden());

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from integration_settings where tenant_id = ?", Integer.class, tenant.tenantId()))
                .isZero();
    }

    private String thresholdValue(UUID tenantId, String key) {
        return jdbcTemplate.queryForObject("""
                select config->>? from integration_settings
                where tenant_id = ? and integration_name = 'policy-thresholds'
                """, String.class, key, tenantId);
    }

    private UUID createUser(TenantRegistrationResult tenant, String role, String email) {
        return tenantUserService.create(
                TenantContext.session(tenant.tenantId(), tenant.slug(), tenant.displayName()),
                new TenantUserService.CreateTenantUserCommand(email, "Non Admin", role, null))
                .id();
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant, UUID userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, userId);
        return session;
    }
}
