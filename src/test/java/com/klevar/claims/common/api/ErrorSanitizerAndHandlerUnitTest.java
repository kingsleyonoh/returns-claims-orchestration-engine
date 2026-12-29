package com.klevar.claims.common.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

class ErrorSanitizerAndHandlerUnitTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-05-18T10:15:30Z"), ZoneOffset.UTC);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new ErrorProbeController())
                .setControllerAdvice(new ApiExceptionHandler(fixedClock))
                .build();
    }

    @Test
    void sanitizesSecretsUrlsPathsAndControlChars() {
        String raw = "Failed connecting to jdbc:postgresql://db:5432/claims with api_key=super-secret-123\n"
                + "Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig rce_AbCdEfGhIjKlMnOpQrStUv "
                + "redis://user:my-pass@redis.internal:6379/0 at C:\\Users\\harri\\secret.pem and /var/storage/file.csv";

        String sanitized = ErrorSanitizer.sanitize(raw, "fallback");

        assertThat(sanitized).doesNotContain("super-secret-123");
        assertThat(sanitized).doesNotContain("eyJhbGciOiJIUzI1NiJ9");
        assertThat(sanitized).doesNotContain("rce_AbCdEfGhIjKlMnOpQrStUv");
        assertThat(sanitized).doesNotContain("my-pass");
        assertThat(sanitized).doesNotContain("jdbc:postgresql://db");
        assertThat(sanitized).doesNotContain("C:\\Users\\harri");
        assertThat(sanitized).doesNotContain("/var/storage/file.csv");
        assertThat(sanitized).doesNotContain("\n");
        assertThat(sanitized).contains("[REDACTED]").contains("[PATH]");
    }

    @Test
    void sanitizesJsonQuotedSecretsAtSignUrlPasswordsOnlyPassUrlsAndAllControlChars() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper();

        String jsonKey = ErrorSanitizer.sanitize("{\"api_key\":\"supersecret123\"}", "fallback");
        assertThat(jsonKey).doesNotContain("supersecret123");
        JsonNode parsedKey = objectMapper.readTree(jsonKey);
        assertThat(parsedKey.get("api_key").asText()).isEqualTo("[REDACTED]");

        String jsonToken = ErrorSanitizer.sanitize("{\"token\": \"abc.def.ghi\", \"ok\": \"yes\"}", "fallback");
        assertThat(jsonToken).doesNotContain("abc.def.ghi");
        JsonNode parsedToken = objectMapper.readTree(jsonToken);
        assertThat(parsedToken.get("token").asText()).isEqualTo("[REDACTED]");
        assertThat(parsedToken.get("ok").asText()).isEqualTo("yes");

        String singleQuoted = ErrorSanitizer.sanitize("{'password': 'my-secret-value'}", "fallback");
        assertThat(singleQuoted).doesNotContain("my-secret-value").contains("'[REDACTED]'");

        String atInPassword = ErrorSanitizer.sanitize(
                "Connection failed for redis://user:p@ssword@redis.internal:6379/0", "fallback");
        assertThat(atInPassword)
                .isEqualTo("Connection failed for redis://[REDACTED]@redis.internal:6379/0")
                .doesNotContain("ssword");

        String onlyPass = ErrorSanitizer.sanitize("redis://:onlypass@host", "fallback");
        assertThat(onlyPass)
                .isEqualTo("redis://[REDACTED]@host")
                .doesNotContain("onlypass");

        String controlChars = ErrorSanitizer.sanitize("bad\u0000input\u001B[31mred\u007Fend\r\n\tmore", "fallback");
        assertThat(controlChars)
                .doesNotContain("\u0000")
                .doesNotContain("\u001B")
                .doesNotContain("\u007F")
                .doesNotContain("\r")
                .doesNotContain("\n")
                .doesNotContain("\t")
                .contains("bad input [31mred end more");
    }

    @Test
    void unexpectedExceptionsReturnGenericInternalErrorWithoutLeakingSecrets() throws Exception {
        mockMvc.perform(get("/probe/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"));
    }

    @Test
    void illegalArgumentMessagesAreSanitizedBeforeReturning() throws Exception {
        mockMvc.perform(get("/probe/bad-arg"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("rce_SecretTokenValue12345"))));
    }

    @Test
    void malformedJsonAndInvalidUuidReturnCleanBadRequest() throws Exception {
        mockMvc.perform(post("/probe/json")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-valid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Malformed request body"));

        mockMvc.perform(get("/probe/items/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid request parameter"));
    }

    @Test
    void unsupportedHttpMethodsStillReturn405InsteadOf500() throws Exception {
        mockMvc.perform(post("/probe/boom"))
                .andExpect(status().isMethodNotAllowed());
    }

    @RestController
    static class ErrorProbeController {

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("SQL failed with password=top-secret-db-pass at /app/var/storage/a.csv");
        }

        @GetMapping("/probe/bad-arg")
        String badArg() {
            throw new IllegalArgumentException("Bad key rce_SecretTokenValue12345 at /var/storage/secret.json");
        }

        @PostMapping("/probe/json")
        String json(@RequestBody Payload payload) {
            return payload.name();
        }

        @GetMapping("/probe/items/{id}")
        String item(@PathVariable UUID id) {
            return id.toString();
        }
    }

    record Payload(String name) {
    }
}
