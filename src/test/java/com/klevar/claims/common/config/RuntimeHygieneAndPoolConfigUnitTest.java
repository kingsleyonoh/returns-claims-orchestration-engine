package com.klevar.claims.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

class RuntimeHygieneAndPoolConfigUnitTest {

    @Test
    void applicationYamlConfiguresBoundedHikariPoolAndRedisTimeouts() throws IOException {
        Properties props = loadApplicationYaml();

        assertThat(props.getProperty("spring.datasource.hikari.maximum-pool-size"))
                .isEqualTo("${DB_POOL_MAX_SIZE:15}");
        assertThat(props.getProperty("spring.datasource.hikari.minimum-idle"))
                .isEqualTo("${DB_POOL_MIN_IDLE:2}");
        assertThat(props.getProperty("spring.datasource.hikari.connection-timeout"))
                .isEqualTo("${DB_POOL_CONNECTION_TIMEOUT_MS:5000}");
        assertThat(props.getProperty("spring.datasource.hikari.idle-timeout"))
                .isEqualTo("${DB_POOL_IDLE_TIMEOUT_MS:300000}");
        assertThat(props.getProperty("spring.datasource.hikari.max-lifetime"))
                .isEqualTo("${DB_POOL_MAX_LIFETIME_MS:1200000}");

        assertThat(props.getProperty("spring.data.redis.timeout"))
                .isEqualTo("${REDIS_COMMAND_TIMEOUT:5s}");
        assertThat(props.getProperty("spring.data.redis.connect-timeout"))
                .isEqualTo("${REDIS_CONNECT_TIMEOUT:3s}");
    }

    @Test
    void gitignoreAndDockerignoreProtectSecretsAndKeyMaterial() throws IOException {
        List<String> gitignore = Files.readAllLines(Path.of(".gitignore"));
        List<String> dockerignore = Files.readAllLines(Path.of(".dockerignore"));

        assertThat(gitignore).contains(".env*", "!.env.example", "**/credentials.json", "**/*.key", "**/*.pem");
        assertThat(dockerignore).contains(".env*", "**/credentials.json", "**/*.key", "**/*.pem");
    }

    private Properties loadApplicationYaml() throws IOException {
        var factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource("application.yml"));
        factory.afterPropertiesSet();
        return Objects.requireNonNull(factory.getObject());
    }
}
