package com.klevar.claims.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class IntegrationApiIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void listsAndPatchesIntegrationSettingsInTenantScope() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("integrations-a");
        TenantRegistrationResult tenantB = registerTenant("integrations-b");

        mockMvc.perform(get("/api/integrations").header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrations[?(@.name == 'delivery-gateway' && @.enabled == false)]").exists())
                .andExpect(jsonPath("$.integrations[?(@.name == 'dispute-workbench' && @.runtimeEnabled == false)]").exists());

        mockMvc.perform(patch("/api/integrations/{name}", "delivery-gateway")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"config\":{\"mode\":\"rest\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("delivery-gateway"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.config.mode").value("rest"));

        mockMvc.perform(get("/api/integrations").header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrations[?(@.name == 'delivery-gateway' && @.enabled == true)]").exists())
                .andExpect(jsonPath("$.integrations[?(@.name == 'delivery-gateway' && @.config.mode == 'rest')]").exists());

        mockMvc.perform(get("/api/integrations").header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.integrations[?(@.name == 'delivery-gateway' && @.enabled == false)]").exists())
                .andExpect(jsonPath("$.integrations[?(@.name == 'delivery-gateway' && @.config.mode == 'rest')]").doesNotExist());

        Integer tenantASettings = jdbcTemplate.queryForObject(
                "select count(*) from integration_settings where tenant_id = ?", Integer.class, tenantA.tenantId());
        assertThat(tenantASettings).isEqualTo(1);
    }

    @Test
    void rejectsUnknownIntegrationNamesWithoutCreatingSettings() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-invalid");

        mockMvc.perform(patch("/api/integrations/{name}", "unknown-system")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(post("/api/integrations/{name}/test", "unknown-system")
                        .header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from integration_settings where tenant_id = ?", Integer.class, tenant.tenantId()))
                .isZero();
    }

    @Test
    void connectionTestAndDeliveryBackfillEndpointsAreReachableWhenRuntimeIntegrationDisabled() throws Exception {
        TenantRegistrationResult tenant = registerTenant("integrations-actions");

        mockMvc.perform(post("/api/integrations/{name}/test", "delivery-gateway")
                        .header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("delivery-gateway"))
                .andExpect(jsonPath("$.status").value("disabled"));

        mockMvc.perform(post("/api/integrations/delivery/backfill")
                        .header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processed").value(0))
                .andExpect(jsonPath("$.status").value("skipped"));
    }

    @Test
    void protectedIntegrationEndpointsRequireApiKey() throws Exception {
        mockMvc.perform(get("/api/integrations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }
}
