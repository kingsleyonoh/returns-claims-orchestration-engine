package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class DuplicateStreamClaimsAuditTaskUnitTest {

    @Test
    void duplicateStreamClaimsAuditTaskIsRegistered() throws IOException {
        String taskBlock = duplicateStreamClaimsAuditTaskBlock();

        assertThat(taskBlock).contains("tasks.register<Test>(\"duplicateStreamClaimsAuditTest\")");
        assertThat(taskBlock).contains("useJUnitPlatform()");
    }

    @Test
    void duplicateStreamClaimsAuditTaskRunsDeliveryConsumerIntegrationCoverage() throws IOException {
        String taskBlock = duplicateStreamClaimsAuditTaskBlock();

        assertThat(taskBlock)
                .contains("includeTestsMatching(\"com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest\")");
    }

    private static String duplicateStreamClaimsAuditTaskBlock() throws IOException {
        String build = Files.readString(Path.of("build.gradle.kts"));
        int start = build.indexOf("tasks.register<Test>(\"duplicateStreamClaimsAuditTest\")");
        assertThat(start)
                .as("duplicate stream claims audit task should be registered in build.gradle.kts")
                .isGreaterThanOrEqualTo(0);
        int end = build.indexOf("tasks.register<JavaExec>(\"seedDemoTenant\")", start);
        assertThat(end)
                .as("duplicate stream claims audit task should be declared before seedDemoTenant")
                .isGreaterThan(start);
        return build.substring(start, end);
    }
}
