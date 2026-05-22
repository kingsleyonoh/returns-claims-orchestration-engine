package com.klevar.claims;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.io.ClassPathResource;

class ClaimsApplicationStartupTest {

    @Test
    void applicationDeclaresExplicitClaimsBasePackage() {
        SpringBootApplication annotation = ClaimsApplication.class.getAnnotation(SpringBootApplication.class);

        assertThat(annotation).isNotNull();
        assertThat(annotation.scanBasePackages()).containsExactly("com.klevar.claims");
    }

    @Test
    void applicationYamlDefinesStartupIdentityAndPortBinding() throws IOException {
        var properties = loadApplicationYaml();

        assertThat(properties.getProperty("spring.application.name"))
                .isEqualTo("returns-claims-orchestration-engine");
        assertThat(properties.getProperty("server.port"))
                .isEqualTo("${PORT:8080}");
    }

    @Test
    void applicationYamlEnablesGracefulShutdownPolicy() throws IOException {
        var properties = loadApplicationYaml();

        assertThat(properties.getProperty("server.shutdown"))
                .isEqualTo("graceful");
        assertThat(properties.getProperty("spring.lifecycle.timeout-per-shutdown-phase"))
                .isEqualTo("30s");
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
