package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class TenantScopedQueriesAuditTaskUnitTest {

    @Test
    void tenantScopedQueriesAuditTaskIsRegistered() throws IOException {
        String taskBlock = tenantScopedQueriesAuditTaskBlock();

        assertThat(taskBlock).contains("tasks.register<Test>(\"tenantScopedQueriesAuditTest\")");
        assertThat(taskBlock).contains("useJUnitPlatform()");
    }

    @Test
    void tenantScopedQueriesAuditTaskRunsTheTwoTenantIntegrationSuite() throws IOException {
        String taskBlock = tenantScopedQueriesAuditTaskBlock();

        assertThat(taskBlock)
                .contains("includeTestsMatching(\"*IntegrationTest\")");
    }

    @Test
    void tenantScopedQueriesAuditTaskExcludesOnlyDedicatedThroughputPerformanceProbe() throws IOException {
        String taskBlock = tenantScopedQueriesAuditTaskBlock();

        assertThat(taskBlock)
                .contains("excludeTestsMatching(")
                .contains("com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest")
                .contains("consumesFiftyTrackingEventsWithinOneSecondForLocalThroughputTarget");
        assertThat(taskBlock)
                .doesNotContain("excludeTestsMatching(\"*PerformanceIntegrationTest\")")
                .doesNotContain("excludeTestsMatching(\""
                        + "com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest\")");
    }

    @Test
    void tenantScopedQueriesAuditTaskDoesNotExcludeTenantOwnedModules() throws IOException {
        String taskBlock = tenantScopedQueriesAuditTaskBlock();

        assertThat(taskBlock)
                .doesNotContain("excludeTags")
                .doesNotContain("excludeTestsMatching(\"*IntegrationTest\")")
                .doesNotContain("excludeTestsMatching(\"*ApiIntegrationTest\")")
                .doesNotContain("excludeTestsMatching(\"*UiIntegrationTest\")")
                .doesNotContain("excludeTestsMatching(\"*JobIntegrationTest\")")
                .doesNotContain("excludeTestsMatching(\"*SchemaMigrationIntegrationTest\")");
    }

    private static String tenantScopedQueriesAuditTaskBlock() throws IOException {
        String build = Files.readString(Path.of("build.gradle.kts"));
        int start = build.indexOf("tasks.register<Test>(\"tenantScopedQueriesAuditTest\")");
        assertThat(start)
                .as("tenant-scoped query audit task should be registered in build.gradle.kts")
                .isGreaterThanOrEqualTo(0);
        int end = build.indexOf("tasks.register<Test>(\"duplicateStreamClaimsAuditTest\")", start);
        assertThat(end)
                .as("tenant-scoped query audit task should be declared before duplicateStreamClaimsAuditTest")
                .isGreaterThan(start);
        return build.substring(start, end);
    }
}
