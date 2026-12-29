buildscript {
    dependencies {
        classpath("org.flywaydb:flyway-database-postgresql:10.20.1")
    }
}

plugins {
    java
    id("org.springframework.boot") version "3.4.0"
    id("io.spring.dependency-management") version "1.1.6"
    id("org.flywaydb.flyway") version "10.20.1"
}

group = "com.klevar"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:unchecked", "-Werror"))
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("io.micrometer:micrometer-tracing-bridge-otel")
    implementation("io.opentelemetry:opentelemetry-exporter-otlp")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")

    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.20.4"))
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
    testImplementation("org.wiremock:wiremock-standalone:3.9.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

flyway {
    url = System.getenv("DATABASE_URL") ?: "jdbc:postgresql://localhost:15432/returns_claims"
    user = System.getenv("POSTGRES_USER") ?: "returns_claims"
    password = System.getenv("POSTGRES_PASSWORD") ?: "placeholder"
    locations = arrayOf("classpath:db/migration", "filesystem:src/main/resources/db/migration")
}

tasks.withType<Test> {
    useJUnitPlatform()
    systemProperty("api.version", System.getenv("DOCKER_API_VERSION") ?: "1.44")
}

tasks.register<Test>("unitTest") {
    description = "Runs JUnit tests whose class names end with UnitTest."
    group = "verification"
    useJUnitPlatform()
    filter {
        includeTestsMatching("*UnitTest")
    }
}

tasks.register<Test>("integrationTest") {
    description = "Runs JUnit tests whose class names end with IntegrationTest."
    group = "verification"
    useJUnitPlatform()
    filter {
        includeTestsMatching("*IntegrationTest")
    }
}

tasks.register<Test>("tenantScopedQueriesAuditTest") {
    description = "Verifies tenant-owned query surfaces through the two-tenant integration test suite."
    group = "verification"
    useJUnitPlatform()
    filter {
        includeTestsMatching("*IntegrationTest")
        excludeTestsMatching(
            "com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest" +
                    ".consumesFiftyTrackingEventsWithinOneSecondForLocalThroughputTarget"
        )
    }
}

tasks.register<Test>("duplicateStreamClaimsAuditTest") {
    description = "Verifies duplicate Delivery Gateway stream messages do not create duplicate claims."
    group = "verification"
    useJUnitPlatform()
    filter {
        includeTestsMatching("com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest")
    }
}

tasks.register<Test>("portfolioCriteriaAuditTest") {
    description = "Verifies PRD portfolio criteria: Java/Spring Boot, Delivery Gateway consumer, ecosystem edges, and Foundry story."
    group = "verification"
    useJUnitPlatform()
    filter {
        includeTestsMatching("com.klevar.claims.PortfolioCriteriaAuditUnitTest")
        includeTestsMatching("com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest")
        includeTestsMatching("com.klevar.claims.integration.DeliveryGatewayRedisStreamClientIntegrationTest")
        includeTestsMatching("com.klevar.claims.integration.DeliveryGatewayRestClientIntegrationTest")
        includeTestsMatching("com.klevar.claims.notification.NotificationHubEventMappingIntegrationTest")
        includeTestsMatching("com.klevar.claims.notification.NotificationOutboxDispatcherIntegrationTest")
        includeTestsMatching("com.klevar.claims.workflow.WorkflowTriggerDispatcherIntegrationTest")
        includeTestsMatching("com.klevar.claims.integration.DisputeWorkbenchIntegrationTest")
        excludeTestsMatching(
            "com.klevar.claims.integration.DeliveryEventConsumerJobIntegrationTest" +
                    ".consumesFiftyTrackingEventsWithinOneSecondForLocalThroughputTarget"
        )
    }
}

tasks.register<Test>("integrationDisabledCoreTest") {
    description = "Runs the full core test suite with optional portfolio integrations forced off."
    group = "verification"
    useJUnitPlatform()
    environment("DELIVERY_GATEWAY_ENABLED", "false")
    environment("NOTIFICATION_HUB_ENABLED", "false")
    environment("WORKFLOW_ENGINE_ENABLED", "false")
    environment("DISPUTE_WORKBENCH_ENABLED", "false")
}

tasks.register<JavaExec>("seedDemoTenant") {
    description = "Seeds the local database with the PRD demo tenant, admin user, carriers, shipments, and claims."
    group = "application"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.klevar.claims.demo.DemoSeedCommand")
}
