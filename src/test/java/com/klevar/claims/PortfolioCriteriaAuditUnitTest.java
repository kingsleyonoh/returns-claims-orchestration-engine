package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PortfolioCriteriaAuditUnitTest {

    @Test
    void javaSpringBootPortfolioProofIsExplicitInBuildApplicationAndReadme() throws IOException {
        String build = read("build.gradle.kts");
        String application = read("src/main/java/com/klevar/claims/ClaimsApplication.java");
        String readme = read("README.md");

        requireAll(build, "Java/Spring Boot build proof",
                "id(\"org.springframework.boot\") version \"3.4.0\"",
                "languageVersion = JavaLanguageVersion.of(21)");
        requireAll(application, "Spring Boot application proof",
                "@SpringBootApplication(scanBasePackages = \"com.klevar.claims\")",
                "SpringApplication.run(ClaimsApplication.class, args)");
        requireAll(readme, "Portfolio-facing Java/Spring Boot proof",
                "Java 21 / Spring Boot 3.4",
                "Adds Java/Spring Boot to the portfolio");
    }

    @Test
    void deliveryGatewayDownstreamConsumerProofIsReachableAndExecutable() throws IOException {
        String consumer = read("src/main/java/com/klevar/claims/integration/DeliveryEventConsumerJob.java");
        String streamClient = read("src/main/java/com/klevar/claims/integration/DeliveryGatewayRedisStreamClient.java");
        String readme = read("README.md");
        String auditTask = portfolioCriteriaAuditTaskBlock();

        requireAll(consumer, "Delivery Gateway downstream consumer job proof",
                "DeliveryEventConsumerJob",
                "ShipmentEventIngestionService",
                "streamClient.readNewEvents",
                "streamClient.acknowledgeAll");
        requireAll(streamClient, "Delivery Gateway Redis consumer-group proof",
                "xGroupCreate",
                "properties.consumerGroup()",
                "ReadOffset.lastConsumed()");
        requireAll(readme, "Portfolio-facing downstream consumer story",
                "first downstream operational consumer",
                "tracking:events",
                "returns-claims-engine");
        requireAll(auditTask, "Delivery Gateway executable audit coverage",
                "DeliveryEventConsumerJobIntegrationTest",
                "DeliveryGatewayRedisStreamClientIntegrationTest");
    }

    @Test
    void ecosystemConnectionsCoverAtLeastFourPortfolioSystems() throws IOException {
        String deliveryRest = read("src/main/java/com/klevar/claims/integration/DeliveryGatewayRestClient.java");
        String notificationHub = read("src/main/java/com/klevar/claims/notification/NotificationHubDispatchClient.java");
        String workflowEngine = read("src/main/java/com/klevar/claims/workflow/WorkflowEngineTriggerClient.java");
        String disputeWorkbench = read("src/main/java/com/klevar/claims/integration/DisputeWorkbenchService.java")
                + read("src/main/java/com/klevar/claims/integration/DisputeWorkbenchClient.java");
        String readme = read("README.md");
        String auditTask = portfolioCriteriaAuditTaskBlock();

        requireAll(deliveryRest, "Delivery Gateway REST connection proof",
                "/api/shipments/{id}",
                "/api/shipments/{id}/events",
                "X-API-Key");
        requireAll(notificationHub, "Notification Hub connection proof",
                "/api/events",
                "X-API-Key",
                "NotificationHubEventEnvelope");
        requireAll(workflowEngine, "Workflow Engine connection proof",
                "/api/workflows/",
                "deadline_escalation",
                "resolution_action");
        requireAll(disputeWorkbench, "Dispute Workbench connection proof",
                "/api/exceptions",
                "rejected_claim",
                "disputed_claim");
        requireAll(readme, "Portfolio-facing ecosystem criteria proof",
                "four shipped public ecosystem systems",
                "Delivery Gateway",
                "Notification Hub",
                "Workflow Engine",
                "Dispute Workbench");
        requireAll(auditTask, "Executable ecosystem audit coverage",
                "DeliveryGatewayRestClientIntegrationTest",
                "NotificationOutboxDispatcherIntegrationTest",
                "WorkflowTriggerDispatcherIntegrationTest",
                "DisputeWorkbenchIntegrationTest");
    }

    @Test
    void foundryStoryIsDocumentedAsTrackingToResolutionClosure() throws IOException {
        String readme = read("README.md");
        String prd = read("docs/returns-claims-orchestration-engine_prd.md");

        requireAll(readme, "README Foundry story proof",
                "The Foundry story: tracking is not resolution",
                "claims orchestration closes the loop",
                "assigning ownership, deadlines, evidence, exports, actions, and audit history");
        requireAll(prd, "PRD Foundry story source of truth",
                "tracking is not resolution",
                "claims orchestration closes the loop");
    }

    @Test
    void portfolioCriteriaAuditTaskIsRegisteredWithFocusedIntegrationCoverage() throws IOException {
        String auditTask = portfolioCriteriaAuditTaskBlock();

        requireAll(auditTask, "portfolio criteria audit task registration",
                "tasks.register<Test>(\"portfolioCriteriaAuditTest\")",
                "useJUnitPlatform()",
                "includeTestsMatching(\"com.klevar.claims.PortfolioCriteriaAuditUnitTest\")");
        requireAll(auditTask, "portfolio criteria connector integration coverage",
                "DeliveryEventConsumerJobIntegrationTest",
                "DeliveryGatewayRestClientIntegrationTest",
                "NotificationOutboxDispatcherIntegrationTest",
                "WorkflowTriggerDispatcherIntegrationTest",
                "DisputeWorkbenchIntegrationTest");
        assertThat(auditTask)
                .contains("excludeTestsMatching(")
                .contains("consumesFiftyTrackingEventsWithinOneSecondForLocalThroughputTarget")
                .doesNotContain("excludeTestsMatching(\"*IntegrationTest\")");
    }

    @Test
    void auditAssertionsFailWhenRequiredEvidenceIsMissing() {
        assertThatThrownBy(() -> requireAll("Java 21 only", "sample missing portfolio proof", "Java 21", "Spring Boot"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("sample missing portfolio proof")
                .hasMessageContaining("Spring Boot");
    }

    private static String portfolioCriteriaAuditTaskBlock() throws IOException {
        String build = read("build.gradle.kts");
        int start = build.indexOf("tasks.register<Test>(\"portfolioCriteriaAuditTest\")");
        assertThat(start)
                .as("portfolio criteria audit task should be registered in build.gradle.kts")
                .isGreaterThanOrEqualTo(0);
        int end = build.indexOf("tasks.register<Test>(\"integrationDisabledCoreTest\")", start);
        assertThat(end)
                .as("portfolio criteria audit task should be declared before integrationDisabledCoreTest")
                .isGreaterThan(start);
        return build.substring(start, end);
    }

    private static void requireAll(String evidence, String criterion, String... snippets) {
        assertThat(evidence).as(criterion).contains(snippets);
    }

    private static String read(String path) throws IOException {
        Path file = Path.of(path);
        assertThat(file).as(path + " must exist").exists();
        return Files.readString(file);
    }
}
