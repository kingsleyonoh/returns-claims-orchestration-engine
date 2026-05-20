package com.klevar.claims.integration;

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
class Phase4SchemaMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_phase4_schema_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @BeforeEach
    void migrateDatabase() {
        Flyway flyway = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();
    }

    @Test
    void phaseFourIntegrationTablesExposePrdColumnsAndTenantOwnedTimestamps() throws Exception {
        try (Connection connection = openConnection()) {
            assertThat(countColumns(connection, "integration_settings", "id", "tenant_id", "integration_name",
                    "enabled", "config", "created_at", "updated_at")).isEqualTo(7);
            assertThat(countColumns(connection, "ingestion_cursors", "id", "tenant_id", "source_name",
                    "consumer_group", "last_message_id", "last_seen_at", "created_at", "updated_at")).isEqualTo(8);
            assertThat(countColumns(connection, "notification_outbox", "id", "tenant_id", "event_type",
                    "event_id", "payload", "status", "attempts", "next_attempt_at", "created_at", "updated_at"))
                    .isEqualTo(10);
            assertThat(countColumns(connection, "workflow_triggers", "id", "tenant_id", "case_id", "trigger_type",
                    "status", "payload", "external_execution_id", "created_at", "updated_at")).isEqualTo(9);
        }
    }

    @Test
    void tenantScopedUniquenessAllowsSameExternalKeysAcrossTenantsOnly() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "phase4-a");
            UUID tenantB = insertTenant(connection, "phase4-b");

            insertIntegrationSetting(connection, tenantA, "delivery_gateway");
            insertIntegrationSetting(connection, tenantB, "delivery_gateway");
            assertThatThrownBy(() -> insertIntegrationSetting(connection, tenantA, "delivery_gateway"))
                    .hasMessageContaining("integration_settings_tenant_name_unique");

            insertCursor(connection, tenantA, "delivery_gateway", "returns-claims-engine");
            insertCursor(connection, tenantB, "delivery_gateway", "returns-claims-engine");
            assertThatThrownBy(() -> insertCursor(connection, tenantA, "delivery_gateway", "returns-claims-engine"))
                    .hasMessageContaining("ingestion_cursors_tenant_source_group_unique");

            insertOutbox(connection, tenantA, "claim.created", "event-1");
            insertOutbox(connection, tenantB, "claim.created", "event-1");
            assertThatThrownBy(() -> insertOutbox(connection, tenantA, "claim.resolved", "event-1"))
                    .hasMessageContaining("notification_outbox_tenant_event_unique");
        }
    }

    @Test
    void integrationRowsHavePrdDefaultsAndRejectInvalidStatuses() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenant = insertTenant(connection, "phase4-defaults");
            UUID claimCase = insertClaimCase(connection, tenant, "CLM-PHASE4-DEFAULTS");

            insertIntegrationSetting(connection, tenant, "notification_hub");
            insertCursor(connection, tenant, "delivery_gateway", "returns-claims-engine");
            insertOutbox(connection, tenant, "claim.created", "event-defaults");
            insertWorkflowTrigger(connection, tenant, claimCase, "deadline_escalation");

            assertThat(integrationEnabled(connection, tenant, "notification_hub")).isFalse();
            assertThat(outboxStatusAndAttempts(connection, tenant, "event-defaults")).isEqualTo("pending:0");
            assertThat(workflowStatus(connection, tenant, claimCase)).isEqualTo("pending");

            assertThatThrownBy(() -> insertOutboxWithStatus(connection, tenant, "event-invalid", "lost"))
                    .hasMessageContaining("notification_outbox_status_check");
            assertThatThrownBy(() -> insertWorkflowWithStatus(connection, tenant, claimCase, "lost"))
                    .hasMessageContaining("workflow_triggers_status_check");
        }
    }

    @Test
    void workflowTriggersRejectCrossTenantClaimCaseReferences() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "phase4-workflow-a");
            UUID tenantB = insertTenant(connection, "phase4-workflow-b");
            UUID tenantBCase = insertClaimCase(connection, tenantB, "CLM-PHASE4-B");

            assertThatThrownBy(() -> insertWorkflowTrigger(connection, tenantA, tenantBCase, "deadline_escalation"))
                    .hasMessageContaining("workflow_triggers_tenant_case_fk");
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
                values (?, ?, 'delivery_exception', 'USD', 'Phase 4 case', now(), now()) returning id
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, claimNumber);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private void insertIntegrationSetting(Connection connection, UUID tenantId, String integrationName) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into integration_settings (tenant_id, integration_name, created_at, updated_at)
                values (?, ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, integrationName);
            statement.executeUpdate();
        }
    }

    private void insertCursor(Connection connection, UUID tenantId, String sourceName, String consumerGroup) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into ingestion_cursors (tenant_id, source_name, consumer_group, created_at, updated_at)
                values (?, ?, ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, sourceName);
            statement.setString(3, consumerGroup);
            statement.executeUpdate();
        }
    }

    private void insertOutbox(Connection connection, UUID tenantId, String eventType, String eventId) throws Exception {
        insertOutboxWithStatus(connection, tenantId, eventId, "pending", eventType);
    }

    private void insertOutboxWithStatus(Connection connection, UUID tenantId, String eventId, String status)
            throws Exception {
        insertOutboxWithStatus(connection, tenantId, eventId, status, "claim.created");
    }

    private void insertOutboxWithStatus(Connection connection, UUID tenantId, String eventId, String status,
            String eventType) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into notification_outbox (tenant_id, event_type, event_id, payload, status, created_at, updated_at)
                values (?, ?, ?, '{}'::jsonb, ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, eventType);
            statement.setString(3, eventId);
            statement.setString(4, status);
            statement.executeUpdate();
        }
    }

    private void insertWorkflowTrigger(Connection connection, UUID tenantId, UUID caseId, String triggerType)
            throws Exception {
        insertWorkflowWithStatus(connection, tenantId, caseId, "pending", triggerType);
    }

    private void insertWorkflowWithStatus(Connection connection, UUID tenantId, UUID caseId, String status)
            throws Exception {
        insertWorkflowWithStatus(connection, tenantId, caseId, status, "deadline_escalation");
    }

    private void insertWorkflowWithStatus(Connection connection, UUID tenantId, UUID caseId, String status,
            String triggerType) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into workflow_triggers (tenant_id, case_id, trigger_type, status, created_at, updated_at)
                values (?, ?, ?, ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, caseId);
            statement.setString(3, triggerType);
            statement.setString(4, status);
            statement.executeUpdate();
        }
    }

    private boolean integrationEnabled(Connection connection, UUID tenantId, String integrationName) throws Exception {
        try (var statement = connection.prepareStatement("""
                select enabled from integration_settings where tenant_id = ? and integration_name = ?
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, integrationName);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getBoolean(1);
            }
        }
    }

    private String outboxStatusAndAttempts(Connection connection, UUID tenantId, String eventId) throws Exception {
        try (var statement = connection.prepareStatement("""
                select status || ':' || attempts from notification_outbox where tenant_id = ? and event_id = ?
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, eventId);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getString(1);
            }
        }
    }

    private String workflowStatus(Connection connection, UUID tenantId, UUID caseId) throws Exception {
        try (var statement = connection.prepareStatement("""
                select status from workflow_triggers where tenant_id = ? and case_id = ?
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, caseId);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getString(1);
            }
        }
    }
}
