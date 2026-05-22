package com.klevar.claims.common.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

class ApiExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-05-18T10:15:30Z"), ZoneOffset.UTC);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ProbeController())
                .setControllerAdvice(new ApiExceptionHandler(fixedClock))
                .build();
    }

    @Test
    void validRequestsPassThroughWithoutErrorEnvelope() throws Exception {
        mockMvc.perform(post("/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trackingNumber\":\"DHL-123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingNumber").value("DHL-123"));
    }

    @Test
    void validationErrorsReturnConsistentStatusCodeAndBodyShape() throws Exception {
        mockMvc.perform(post("/probe")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trackingNumber\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").value("2026-05-18T10:15:30Z"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("Request validation failed"))
                .andExpect(jsonPath("$.path").value("/probe"))
                .andExpect(jsonPath("$.validationErrors[0].field").value("trackingNumber"))
                .andExpect(jsonPath("$.validationErrors[0].code").value("NotBlank"));
    }

    @Test
    void missingQueryParameterReturnsSameErrorEnvelopeShape() throws Exception {
        mockMvc.perform(get("/probe/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").value("2026-05-18T10:15:30Z"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("MISSING_REQUEST_PARAMETER"))
                .andExpect(jsonPath("$.message").value("Required request parameter is missing"))
                .andExpect(jsonPath("$.path").value("/probe/search"))
                .andExpect(jsonPath("$.validationErrors[0].field").value("trackingNumber"));
    }

    @Validated
    @RestController
    static class ProbeController {
        @PostMapping("/probe")
        ProbeResponse create(@Valid @RequestBody ProbeRequest request) {
            return new ProbeResponse(request.trackingNumber());
        }

        @GetMapping("/probe/search")
        ProbeResponse search(@RequestParam String trackingNumber) {
            return new ProbeResponse(trackingNumber);
        }
    }

    record ProbeRequest(@NotBlank String trackingNumber) {
    }

    record ProbeResponse(String trackingNumber) {
    }
}
