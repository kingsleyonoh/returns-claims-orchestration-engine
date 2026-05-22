package com.klevar.claims.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class DemoSeedServiceIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_demo_seed_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-05-19T12:00:00Z"), ZoneOffset.UTC);

    private DemoSeedService service;

    @BeforeEach
    void resetDatabase() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load()
                .clean();

        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        service = new DemoSeedService(FIXED_CLOCK);
    }

    @Test
    void seedsDemoTenantAdminCarriersAndProductionShipmentClaimScaffoldIdempotently() throws Exception {
        try (Connection connection = openConnection()) {
            DemoSeedResult first = service.seed(connection, configuration("rce_test_demo_key"));
            DemoSeedResult second = service.seed(connection, configuration("rce_test_demo_key"));

            assertThat(first.tenantCreated()).isTrue();
            assertThat(second.tenantCreated()).isFalse();
            UUID tenantId = tenantId(connection, "demo");
            assertThat(count(connection, "tenants where slug='demo' and api_key_hash like 'sha256$%'"))
                    .isEqualTo(1);
            assertThat(count(connection, "tenant_users where tenant_id='" + tenantId
                    + "' and email='admin@demo.returns.example' and role='admin'"))
                    .isEqualTo(1);
            assertThat(count(connection, "carrier_accounts where tenant_id='" + tenantId + "'"))
                    .isEqualTo(4);
            assertThat(count(connection, "shipments where tenant_id='" + tenantId + "'"))
                    .isEqualTo(5);
            assertThat(count(connection, "claim_cases where tenant_id='" + tenantId + "'"))
                    .isEqualTo(3);
            assertThat(count(connection, "claim_cases where tenant_id='" + tenantId
                    + "' and classification ? 'evidenceChecklist'"))
                    .isEqualTo(3);
            assertThat(count(connection, "shipments where tenant_id <> '" + tenantId + "'"))
                    .isZero();
        }
    }

    @Test
    void rejectsBlankPepperBeforeWritingDemoRows() throws Exception {
        try (Connection connection = openConnection()) {
            assertThatThrownBy(() -> service.seed(connection, new DemoSeedConfiguration(
                    "demo", "Demo Returns Co", "Demo Returns Co Ltd",
                    "admin@demo.returns.example", "Demo Admin", "UTC", "USD",
                    "rce_test_demo_key", " ")))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("apiKeyPepper");
            assertThat(count(connection, "tenants where slug='demo'"))
                    .isZero();
        }
    }

    @Test
    void productionSchemaIncludesShipmentAndClaimTablesRequiredByDemoSeed() throws Exception {
        try (Connection connection = openConnection()) {
            assertThat(count(connection,
                    "information_schema.tables where table_schema='public' and table_name='shipments'"))
                    .isEqualTo(1);
            assertThat(count(connection,
                    "information_schema.tables where table_schema='public' and table_name='claim_cases'"))
                    .isEqualTo(1);
            assertThat(count(connection,
                    "information_schema.columns where table_schema='public' and table_name='shipments' "
                            + "and column_name in ('tenant_id','created_at','updated_at','tracking_number','current_status')"))
                    .isEqualTo(5);
            assertThat(count(connection,
                    "information_schema.columns where table_schema='public' and table_name='claim_cases' "
                            + "and column_name in ('tenant_id','created_at','updated_at','claim_number','classification')"))
                    .isEqualTo(5);
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private DemoSeedConfiguration configuration(String apiKey) {
        return new DemoSeedConfiguration(
                "demo", "Demo Returns Co", "Demo Returns Co Ltd",
                "admin@demo.returns.example", "Demo Admin", "UTC", "USD",
                apiKey, "placeholder-api-key-pepper");
    }

    private UUID tenantId(Connection connection, String slug) throws Exception {
        try (var statement = connection.prepareStatement("select id from tenants where slug=?")) {
            statement.setString(1, slug);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private int count(Connection connection, String fromClause) throws Exception {
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery("select count(*) from " + fromClause)) {
            assertThat(rows.next()).isTrue();
            return rows.getInt(1);
        }
    }
}
