package com.klevar.claims.tenant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class TenantSchemaMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_schema_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @BeforeEach
    void migrateSchema() {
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
    }

    @Test
    void tenantFoundationTablesExposePrdColumnsAndTenantOwnedTimestamps() throws Exception {
        assertThat(columnsFor("tenants")).contains(
                "id",
                "slug",
                "display_name",
                "legal_name",
                "api_key_hash",
                "timezone",
                "default_currency",
                "self_registration_source",
                "is_active",
                "created_at",
                "updated_at");

        assertThat(columnsFor("tenant_users")).contains(
                "id",
                "tenant_id",
                "email",
                "display_name",
                "role",
                "password_hash",
                "is_active",
                "created_at",
                "updated_at");

        assertThat(columnsFor("carrier_accounts")).contains(
                "id",
                "tenant_id",
                "carrier",
                "display_name",
                "claims_portal_url",
                "claim_deadline_days",
                "evidence_requirements",
                "export_format",
                "enabled",
                "created_at",
                "updated_at");
    }

    @Test
    void tenantUsersAreTenantScopedAndEnforceValidRoles() throws Exception {
        UUID tenantA = insertTenant("tenant-a", "hash-a");
        UUID tenantB = insertTenant("tenant-b", "hash-b");

        insertTenantUser(tenantA, "ops@example.com", "admin");
        insertTenantUser(tenantB, "ops@example.com", "viewer");

        assertThatThrownBy(() -> insertTenantUser(tenantA, "ops@example.com", "agent"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("tenant_users_tenant_id_email_key");

        assertThatThrownBy(() -> insertTenantUser(tenantA, "bad-role@example.com", "owner"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("tenant_users_role_check");
    }

    @Test
    void carrierAccountsAreTenantScopedAndEnforceValidCarriers() throws Exception {
        UUID tenantA = insertTenant("tenant-a", "hash-a");
        UUID tenantB = insertTenant("tenant-b", "hash-b");

        insertCarrierAccount(tenantA, "dhl", "Primary DHL");
        insertCarrierAccount(tenantB, "dhl", "Primary DHL");

        assertThatThrownBy(() -> insertCarrierAccount(tenantA, "dhl", "Primary DHL"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("carrier_accounts_tenant_id_carrier_display_name_key");

        assertThatThrownBy(() -> insertCarrierAccount(tenantA, "ups", "UPS"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("carrier_accounts_carrier_check");
    }

    private List<String> columnsFor(String tableName) throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.prepareStatement("""
                        select column_name
                        from information_schema.columns
                        where table_schema = 'public' and table_name = ?
                        order by ordinal_position
                        """)) {
            statement.setString(1, tableName);
            try (var results = statement.executeQuery()) {
                var columns = new java.util.ArrayList<String>();
                while (results.next()) {
                    columns.add(results.getString("column_name"));
                }
                return columns;
            }
        }
    }

    private UUID insertTenant(String slug, String hash) throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.prepareStatement("""
                        insert into tenants (slug, display_name, api_key_hash)
                        values (?, ?, ?)
                        returning id
                        """)) {
            statement.setString(1, slug);
            statement.setString(2, slug + " display");
            statement.setString(3, hash);
            try (var results = statement.executeQuery()) {
                assertThat(results.next()).isTrue();
                return results.getObject("id", UUID.class);
            }
        }
    }

    private void insertTenantUser(UUID tenantId, String email, String role) throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.prepareStatement("""
                        insert into tenant_users (tenant_id, email, display_name, role)
                        values (?, ?, ?, ?)
                        """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, email);
            statement.setString(3, email);
            statement.setString(4, role);
            statement.executeUpdate();
        }
    }

    private void insertCarrierAccount(UUID tenantId, String carrier, String displayName) throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var statement = connection.prepareStatement("""
                        insert into carrier_accounts (tenant_id, carrier, display_name)
                        values (?, ?, ?)
                        """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, carrier);
            statement.setString(3, displayName);
            statement.executeUpdate();
        }
    }
}
