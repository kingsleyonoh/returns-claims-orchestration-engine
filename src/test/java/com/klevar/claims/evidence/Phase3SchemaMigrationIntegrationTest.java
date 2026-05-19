package com.klevar.claims.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class Phase3SchemaMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_phase3_schema_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @BeforeEach
    void migrateDatabase() {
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
    void phaseThreeTablesExposePrdColumnsAndTenantOwnedTimestamps() throws Exception {
        try (Connection connection = openConnection()) {
            assertThat(countColumns(connection, "evidence_items", "id", "tenant_id", "case_id", "evidence_type",
                    "title", "storage_ref", "content_hash", "captured_at", "payload", "created_at", "updated_at"))
                    .isEqualTo(11);
            assertThat(countColumns(connection, "resolution_actions", "id", "tenant_id", "case_id", "action_type",
                    "status", "idempotency_key", "payload", "result", "run_after", "created_at", "updated_at"))
                    .isEqualTo(11);
            assertThat(countColumns(connection, "carrier_exports", "id", "tenant_id", "case_id", "carrier", "format",
                    "status", "file_path", "payload_snapshot", "submitted_at", "failure_reason", "created_at",
                    "updated_at"))
                    .isEqualTo(12);
        }
    }

    @Test
    void childTablesRejectCrossTenantClaimCaseReferences() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "phase3-a");
            UUID tenantB = insertTenant(connection, "phase3-b");
            UUID tenantBCase = insertClaimCase(connection, tenantB, "CLM-PHASE3-B");

            assertThatThrownBy(() -> insertEvidence(connection, tenantA, tenantBCase))
                    .hasMessageContaining("evidence_items_tenant_case_fk");
            assertThatThrownBy(() -> insertResolutionAction(connection, tenantA, tenantBCase, "cross-action"))
                    .hasMessageContaining("resolution_actions_tenant_case_fk");
            assertThatThrownBy(() -> insertCarrierExport(connection, tenantA, tenantBCase))
                    .hasMessageContaining("carrier_exports_tenant_case_fk");
        }
    }

    @Test
    void resolutionActionsDeduplicateIdempotencyKeysWithinTenantOnly() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "idem-a");
            UUID tenantB = insertTenant(connection, "idem-b");
            UUID caseA = insertClaimCase(connection, tenantA, "CLM-IDEM-A");
            UUID caseB = insertClaimCase(connection, tenantB, "CLM-IDEM-B");

            insertResolutionAction(connection, tenantA, caseA, "refund:order-100");
            insertResolutionAction(connection, tenantB, caseB, "refund:order-100");

            assertThatThrownBy(() -> insertResolutionAction(connection, tenantA, caseA, "refund:order-100"))
                    .hasMessageContaining("resolution_actions_tenant_idempotency_key");
            assertThat(countRows(connection, "resolution_actions")).isEqualTo(2);
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private int countColumns(Connection connection, String tableName, String... columns) throws Exception {
        try (var statement = connection.prepareStatement("""
                select count(*) from information_schema.columns
                where table_schema='public' and table_name=? and column_name = any (?::text[])
                """)) {
            statement.setString(1, tableName);
            statement.setArray(2, connection.createArrayOf("text", columns));
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getInt(1);
            }
        }
    }

    private UUID insertTenant(Connection connection, String slug) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into tenants (slug, display_name, api_key_hash, timezone, default_currency, created_at, updated_at)
                values (?, ?, 'sha256$placeholder', 'UTC', 'USD', now(), now()) returning id
                """)) {
            statement.setString(1, slug);
            statement.setString(2, "Tenant " + slug);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private UUID insertClaimCase(Connection connection, UUID tenantId, String claimNumber) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into claim_cases (tenant_id, claim_number, case_type, currency, summary, created_at, updated_at)
                values (?, ?, 'delivery_exception', 'USD', 'Phase 3 case', now(), now()) returning id
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, claimNumber);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private void insertEvidence(Connection connection, UUID tenantId, UUID caseId) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into evidence_items (tenant_id, case_id, evidence_type, title, created_at, updated_at)
                values (?, ?, 'tracking_history', 'Tracking history', now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, caseId);
            statement.executeUpdate();
        }
    }

    private void insertResolutionAction(Connection connection, UUID tenantId, UUID caseId, String idempotencyKey)
            throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into resolution_actions (tenant_id, case_id, action_type, idempotency_key, created_at, updated_at)
                values (?, ?, 'refund', ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, caseId);
            statement.setString(3, idempotencyKey);
            statement.executeUpdate();
        }
    }

    private void insertCarrierExport(Connection connection, UUID tenantId, UUID caseId) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into carrier_exports (tenant_id, case_id, carrier, format, created_at, updated_at)
                values (?, ?, 'dhl', 'csv', now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, caseId);
            statement.executeUpdate();
        }
    }

    private int countRows(Connection connection, String tableName) throws Exception {
        try (var statement = connection.createStatement();
                var rows = statement.executeQuery("select count(*) from " + tableName)) {
            rows.next();
            return rows.getInt(1);
        }
    }
}
