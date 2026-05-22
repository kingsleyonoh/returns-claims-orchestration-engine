package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

class FlywayStartupInfrastructureTest {

    private static final Path BUILD_FILE = Path.of("build.gradle.kts");
    private static final Path MIGRATION_DIR = Path.of("src/main/resources/db/migration");
    private static final Path PROD_COMPOSE = Path.of("docker-compose.prod.yml");

    @Test
    void gradleExposesFlywayMigrateTaskForLocalMigrationRuns() throws IOException {
        String buildFile = Files.readString(BUILD_FILE);

        assertThat(buildFile).contains("id(\"org.flywaydb.flyway\")");
        assertThat(buildFile).contains("flyway {");
        assertThat(buildFile).contains("filesystem:src/main/resources/db/migration");
        assertThat(buildFile).contains("POSTGRES_USER");
        assertThat(buildFile).contains("POSTGRES_PASSWORD");
    }

    @Test
    void applicationStartupRunsClasspathFlywayMigrations() throws IOException {
        var properties = loadApplicationYaml();

        assertThat(properties.getProperty("spring.flyway.enabled")).isEqualTo("true");
        assertThat(properties.getProperty("spring.flyway.locations")).isEqualTo("classpath:db/migration");
        assertThat(properties.getProperty("spring.datasource.username")).isEqualTo("${POSTGRES_USER:returns_claims}");
        assertThat(properties.getProperty("spring.datasource.password")).isEqualTo("${POSTGRES_PASSWORD:placeholder}");
    }

    @Test
    void migrationDirectoryContainsVersionedInitialMigration() throws IOException {
        assertThat(MIGRATION_DIR).isDirectory();

        try (var migrations = Files.list(MIGRATION_DIR)) {
            assertThat(migrations.map(path -> path.getFileName().toString()))
                    .contains("V1__initialize_database.sql");
        }
    }

    @Test
    void productionComposeKeepsFlywayEnabledAndUsesEnvBackedDatabaseCredentials() throws IOException {
        String compose = Files.readString(PROD_COMPOSE);

        assertThat(compose).contains("SPRING_FLYWAY_ENABLED: ${SPRING_FLYWAY_ENABLED:-true}");
        assertThat(compose).contains("SPRING_DATASOURCE_USERNAME: ${POSTGRES_USER:-returns_claims}");
        assertThat(compose).contains("SPRING_DATASOURCE_PASSWORD: ${POSTGRES_PASSWORD}");
    }

    private java.util.Properties loadApplicationYaml() throws IOException {
        var resource = new ClassPathResource("application.yml");
        assertThat(resource.exists()).as("application.yml must exist on the runtime classpath").isTrue();

        var factory = new YamlPropertiesFactoryBean();
        factory.setResources(resource);
        factory.afterPropertiesSet();
        return Objects.requireNonNull(factory.getObject());
    }
}
