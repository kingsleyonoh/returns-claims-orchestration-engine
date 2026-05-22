package com.klevar.claims.tenant;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;

class TenantUserApiIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void usersApiCreatesListsAndPatchesOnlyCurrentTenantUsers() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("users-a");
        TenantRegistrationResult tenantB = registerTenant("users-b");

        mockMvc.perform(post("/api/users")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "Agent@One.example",
                                  "displayName": "Agent One",
                                  "role": "agent",
                                  "passwordHash": "encoded-agent-password"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("agent@one.example"))
                .andExpect(jsonPath("$.role").value("agent"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mockMvc.perform(post("/api/users")
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"other@tenant.example","displayName":"Other Tenant","role":"manager"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/users").header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.users.length()").value(2))
                .andExpect(jsonPath("$.users[?(@.email == 'agent@one.example')]").exists())
                .andExpect(jsonPath("$.users[?(@.email == 'other@tenant.example')]").doesNotExist());

        String userId = jdbcTemplate.queryForObject(
                "select id::text from tenant_users where tenant_id=? and email='agent@one.example'",
                String.class,
                tenantA.tenantId());

        mockMvc.perform(patch("/api/users/{id}", userId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Senior Agent","role":"manager","active":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.displayName").value("Senior Agent"))
                .andExpect(jsonPath("$.role").value("manager"))
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void usersApiRejectsUnauthenticatedInvalidDuplicateAndCrossTenantMutations() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("users-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("users-invalid-b");
        String tenantAUserId = adminUserId(tenantA.tenantId()).toString();

        mockMvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/users")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-email","displayName":"","role":"owner"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/users")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"duplicate@example.com","displayName":"Duplicate","role":"viewer"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/users")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"DUPLICATE@example.com","displayName":"Duplicate Again","role":"viewer"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_CONFLICT"));

        mockMvc.perform(patch("/api/users/{id}", tenantAUserId)
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"displayName":"Cross Tenant"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }
}
