package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class IntegrationDisabledCoreSuiteTaskUnitTest {

    @Test
    void integrationDisabledCoreSuiteTaskForcesOptionalIntegrationsOff() throws IOException {
        String taskBlock = integrationDisabledTaskBlock();

        assertThat(taskBlock)
                .contains("environment(\"DELIVERY_GATEWAY_ENABLED\", \"false\")")
                .contains("environment(\"NOTIFICATION_HUB_ENABLED\", \"false\")")
                .contains("environment(\"WORKFLOW_ENGINE_ENABLED\", \"false\")")
                .contains("environment(\"DISPUTE_WORKBENCH_ENABLED\", \"false\")");
    }

    @Test
    void integrationDisabledCoreSuiteTaskRunsFullSuiteWithoutNarrowingFilters() throws IOException {
        String taskBlock = integrationDisabledTaskBlock();

        assertThat(taskBlock).contains("useJUnitPlatform()");
        assertThat(taskBlock)
                .doesNotContain("includeTestsMatching")
                .doesNotContain("excludeTestsMatching")
                .doesNotContain("filter {");
    }

    private static String integrationDisabledTaskBlock() throws IOException {
        String build = Files.readString(Path.of("build.gradle.kts"));
        int start = build.indexOf("tasks.register<Test>(\"integrationDisabledCoreTest\")");
        assertThat(start)
                .as("integration-disabled audit task should be registered in build.gradle.kts")
                .isGreaterThanOrEqualTo(0);
        int end = build.indexOf("tasks.register<JavaExec>(\"seedDemoTenant\")", start);
        assertThat(end)
                .as("integration-disabled audit task should be declared before seedDemoTenant")
                .isGreaterThan(start);
        return build.substring(start, end);
    }
}
