package com.klevar.claims.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PlaywrightWebServerConfigurationTest {

    private static final Path CONFIG = Path.of("playwright.config.ts");

    @Test
    void playwrightStartsTheSpringBootServerForRealHttpApiSpecs() throws IOException {
        String config = Files.readString(CONFIG);

        assertThat(config).contains("webServer:");
        assertThat(config).contains("bootRun");
        assertThat(config).contains("SELF_REGISTRATION_ENABLED");
        assertThat(config).contains("API_KEY_PEPPER");
        assertThat(config).contains("127.0.0.1:8080");
    }
}
