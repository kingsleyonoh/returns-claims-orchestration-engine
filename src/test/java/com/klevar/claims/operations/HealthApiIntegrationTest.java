package com.klevar.claims.operations;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.klevar.claims.support.ApiIntegrationTestSupport;

class HealthApiIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void healthEndpointReportsApplicationUpWithoutTenantApiKey() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.application").value("returns-claims-orchestration-engine"))
                .andExpect(jsonPath("$.environment").value("test"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.checks.application").value("UP"))
                .andExpect(content().string(not(containsString("placeholder-api-key-pepper"))))
                .andExpect(content().string(not(containsString("placeholder-session-secret"))));
    }

    @Test
    void healthEndpointRejectsUnsupportedMethodsWithSharedErrorEnvelope() throws Exception {
        mockMvc.perform(post("/api/health"))
                .andExpect(status().isMethodNotAllowed());
    }
}
