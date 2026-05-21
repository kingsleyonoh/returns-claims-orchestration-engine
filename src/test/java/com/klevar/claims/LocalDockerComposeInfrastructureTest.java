package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class LocalDockerComposeInfrastructureTest {

    private static final Path COMPOSE_FILE = Path.of("docker-compose.yml");
    private static final Path DOCKERFILE = Path.of("Dockerfile");

    @Test
    void localComposeDefinesSpringBootPostgresAndRedisServices() throws IOException {
        String compose = readComposeFile();

        assertThat(compose).contains("  app:");
        assertThat(compose).contains("  postgres:");
        assertThat(compose).contains("  redis:");
        assertThat(compose).contains("image: postgres:16-alpine");
        assertThat(compose).contains("image: redis:7-alpine");
    }

    @Test
    void localComposeWiresSpringBootToInternalPostgresAndRedisHosts() throws IOException {
        String compose = readComposeFile();

        assertThat(compose).contains("SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/returns_claims");
        assertThat(compose).contains("SPRING_DATA_REDIS_URL: redis://redis:6379");
        assertThat(compose).contains("DATABASE_URL: jdbc:postgresql://postgres:5432/returns_claims");
        assertThat(compose).contains("REDIS_URL: redis://redis:6379");
        assertThat(compose).contains("condition: service_healthy");
    }

    @Test
    void localComposeKeepsSecretValuesConfigurableInsteadOfCommitted() throws IOException {
        String compose = readComposeFile();

        assertThat(compose).contains("POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:-placeholder}");
        assertThat(compose).contains("SESSION_SECRET: ${SESSION_SECRET:-placeholder}");
        assertThat(compose).contains("API_KEY_PEPPER: ${API_KEY_PEPPER:-placeholder}");
        assertThat(compose).doesNotContain("POSTGRES_PASSWORD: returns_claims");
    }

    @Test
    void dockerfileNormalizesGradleWrapperLineEndingsForLinuxBuildImage() throws IOException {
        assertThat(DOCKERFILE).as("Dockerfile must exist for the local app compose service build").exists();

        String dockerfile = Files.readString(DOCKERFILE);

        assertThat(dockerfile).contains("sed -i 's/\\r$//' gradlew");
        assertThat(dockerfile).contains("sh ./gradlew clean bootJar --no-daemon");
    }

    @Test
    void localComposeProvidesHealthChecksAndConfigurableDevelopmentPorts() throws IOException {
        String compose = readComposeFile();

        assertThat(compose).contains("\"${APP_PORT:-8080}:8080\"");
        assertThat(compose).contains("\"${POSTGRES_PORT:-15432}:5432\"");
        assertThat(compose).contains("\"${REDIS_PORT:-16379}:6379\"");
        assertThat(compose).contains("pg_isready -U returns_claims -d returns_claims");
        assertThat(compose).contains("redis-cli ping");
    }

    @Test
    void localComposeAppHealthCheckWaitsForSpringBootReadiness() throws IOException {
        String compose = readComposeFile();

        assertThat(compose).contains("wget -qO- http://localhost:8080/api/health");
        assertThat(compose).contains("grep -q '\\\"status\\\":\\\"UP\\\"'");
    }

    private String readComposeFile() throws IOException {
        assertThat(COMPOSE_FILE).as("local docker-compose.yml must exist at the project root").exists();
        return Files.readString(COMPOSE_FILE);
    }
}
