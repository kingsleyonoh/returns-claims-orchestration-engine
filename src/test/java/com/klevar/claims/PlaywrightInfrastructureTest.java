package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PlaywrightInfrastructureTest {

    @Test
    void packageJsonDocumentsPlaywrightSmokeTestCommand() throws IOException {
        String packageJson = Files.readString(Path.of("package.json"));

        assertThat(packageJson).contains("\"test:e2e\": \"playwright test\"");
        assertThat(packageJson).contains("\"@playwright/test\"");
    }

    @Test
    void playwrightConfigAndSmokeSpecArePresent() {
        assertThat(Path.of("playwright.config.ts")).exists();
        assertThat(Path.of("tests/playwright/browser-smoke.spec.ts")).exists();
    }
}
