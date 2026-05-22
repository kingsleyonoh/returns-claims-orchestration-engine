package com.klevar.claims.docs;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class ReadmeDocumentationUnitTest {

    private static final Path README = Path.of("README.md");

    @Test
    void readmeDocumentsOnboardingLocalRunEnvironmentTestsAndIntegrationSetup() throws IOException {
        String readme = readReadme();

        assertThat(readme).contains("# Returns & Claims Orchestration Engine");
        assertThat(readme).contains("## Onboarding");
        assertThat(readme).contains("cp .env.example .env.local");
        assertThat(readme).contains("docker compose up -d postgres redis");
        assertThat(readme).contains("./gradlew bootRun");
        assertThat(readme).contains("docker compose up --build app");
        assertThat(readme).contains("./gradlew seedDemoTenant");
        assertThat(readme).contains("/register");

        assertThat(readme).contains("## Environment configuration");
        assertThat(readme).contains("DATABASE_URL", "REDIS_URL", "SESSION_SECRET", "API_KEY_PEPPER");
        assertThat(readme).contains("SELF_REGISTRATION_ENABLED", "LOCAL_STORAGE_PATH", "METRICS_ENABLED");

        assertThat(readme).contains("## Testing");
        assertThat(readme).contains("./gradlew test");
        assertThat(readme).contains("./gradlew check");
        assertThat(readme).contains("npx playwright test");

        assertThat(readme).contains("## Optional integrations");
        assertThat(readme).contains("Delivery Gateway", "Notification Hub", "Workflow Engine", "Dispute Workbench");
        assertThat(readme).contains("tracking:events", "returns-claims-engine");
        assertThat(readme).contains("disabled by default");
    }

    @Test
    void readmeDocumentsStandaloneModeAndDoesNotRequireOptionalPortfolioServices() throws IOException {
        String readme = readReadme();

        assertThat(readme).contains("Manual shipment and claim workflows work without optional integrations");
        assertThat(readme).contains("Do not enable optional connectors unless you have local or sandbox endpoints");
        assertThat(readme).contains("Carrier API claim submission is intentionally out of MVP scope");
    }

    @Test
    void readmeKeepsSecretsOutOfDocsAndPointsToPlaceholderEnvValues() throws IOException {
        String readme = readReadme();

        assertThat(readme).contains("Do not commit real secrets");
        assertThat(readme).contains("your-key-here");
        assertThat(readme).contains(".env.example");
        assertThat(readme).doesNotContain("sk_live_", "ghp_", "xoxb-", "AKIA");
    }

    private String readReadme() throws IOException {
        assertThat(README).as("README.md must exist at the project root").exists();
        return Files.readString(README);
    }
}
