package com.klevar.claims.ui;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.klevar.claims.support.ApiIntegrationTestSupport;

class BaseUiLayoutIntegrationTest extends ApiIntegrationTestSupport {

    @Test
    void registerShellRendersBaseLayoutWithHtmxTailwindAndAlpineWiring() throws Exception {
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-theme=\"returns-claims\"")))
                .andExpect(content().string(containsString("/static/css/app.css")))
                .andExpect(content().string(containsString("https://unpkg.com/htmx.org@2.0.4")))
                .andExpect(content().string(containsString("https://unpkg.com/alpinejs@3.14.8")))
                .andExpect(content().string(containsString("x-data=\"uiShell()\"")))
                .andExpect(content().string(containsString("Create your tenant")))
                .andExpect(content().string(containsString("hx-boost=\"true\"")));
    }

    @Test
    void uiAssetsAreServedAndInvalidRegisterPostRendersValidation() throws Exception {
        mockMvc.perform(get("/static/css/app.css"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/css")))
                .andExpect(content().string(containsString("--rce-surface")))
                .andExpect(content().string(containsString(".rce-card")));

        mockMvc.perform(post("/register"))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("validationErrors"))
                .andExpect(content().string(containsString("Registration could not be completed")));
    }
}
