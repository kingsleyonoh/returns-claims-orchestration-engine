package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class GradleTestingInfrastructureTest {

    private static final Path BUILD_FILE = Path.of("build.gradle.kts");

    @Test
    void gradleDeclaresJUnitPlatformAndAssertJTestingStackExplicitly() throws IOException {
        String buildFile = Files.readString(BUILD_FILE);

        assertThat(buildFile).contains("testImplementation(\"org.junit.jupiter:junit-jupiter\")");
        assertThat(buildFile).contains("testImplementation(\"org.assertj:assertj-core\")");
        assertThat(buildFile).contains("testRuntimeOnly(\"org.junit.platform:junit-platform-launcher\")");
        assertThat(buildFile).contains("useJUnitPlatform()");
    }

    @Test
    void gradleDefinesSeparatedUnitAndIntegrationTestFiltersForYoloTiers() throws IOException {
        String buildFile = Files.readString(BUILD_FILE);

        assertThat(buildFile).contains("tasks.register<Test>(\"unitTest\")");
        assertThat(buildFile).contains("*UnitTest");
        assertThat(buildFile).contains("tasks.register<Test>(\"integrationTest\")");
        assertThat(buildFile).contains("*IntegrationTest");
    }

    @Test
    void junitAndAssertJAssertionsExecuteInTheProjectTestRuntime() {
        assertThat("returns-claims").startsWith("returns").endsWith("claims");
    }
}
