package com.klevar.claims.shipment;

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
class ShipmentCoreSchemaMigrationIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_shipment_schema_test")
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
    void productionSchemaContainsTenantScopedShipmentClaimEventAndAuditTables() throws Exception {
        try (Connection connection = openConnection()) {
            assertThat(countColumns(connection, "shipments", "tenant_id", "created_at", "updated_at",
                    "tracking_number", "carrier", "current_status", "recipient_snapshot",
                    "delivery_address_snapshot"))
                    .isEqualTo(8);
            assertThat(countColumns(connection, "shipment_events", "tenant_id", "created_at", "updated_at",
                    "shipment_id", "source_event_id", "carrier", "status", "occurred_at", "payload",
                    "dedup_key"))
                    .isEqualTo(10);
            assertThat(countColumns(connection, "claim_cases", "tenant_id", "created_at", "updated_at",
                    "shipment_id", "claim_number", "case_type", "status", "priority", "currency",
                    "summary", "classification"))
                    .isEqualTo(11);
            assertThat(countColumns(connection, "audit_log", "tenant_id", "created_at", "updated_at",
                    "actor_type", "entity_type", "entity_id", "action", "before_state", "after_state"))
                    .isEqualTo(9);
        }
    }

    @Test
    void shipmentEventsDeduplicateWithinTenantButAllowSameDedupKeyAcrossTenants() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "event-a");
            UUID tenantB = insertTenant(connection, "event-b");
            UUID shipmentA = insertShipment(connection, tenantA, "dhl", "A-TRACK-1");
            UUID shipmentB = insertShipment(connection, tenantB, "dhl", "B-TRACK-1");

            insertEvent(connection, tenantA, shipmentA, "dhl:duplicate-key");
            insertEvent(connection, tenantB, shipmentB, "dhl:duplicate-key");

            assertThatThrownBy(() -> insertEvent(connection, tenantA, shipmentA, "dhl:duplicate-key"))
                    .hasMessageContaining("shipment_events_tenant_dedup_key");
            assertThat(countRows(connection, "shipment_events"))
                    .isEqualTo(2);
        }
    }

    @Test
    void childTablesRejectCrossTenantParentAndOwnerReferences() throws Exception {
        try (Connection connection = openConnection()) {
            UUID tenantA = insertTenant(connection, "relation-a");
            UUID tenantB = insertTenant(connection, "relation-b");
            UUID tenantBShipment = insertShipment(connection, tenantB, "dhl", "B-REL-TRACK");
            UUID tenantBUser = insertTenantUser(connection, tenantB, "owner-b@example.test");

            assertThatThrownBy(() -> insertEvent(connection, tenantA, tenantBShipment, "cross-tenant-event"))
                    .hasMessageContaining("shipment_events_tenant_shipment_fk");
            assertThatThrownBy(() -> insertClaimCase(connection, tenantA, tenantBShipment, null, "CLAIM-CROSS-SHIP"))
                    .hasMessageContaining("claim_cases_tenant_shipment_fk");
            assertThatThrownBy(() -> insertClaimCase(connection, tenantA, null, tenantBUser, "CLAIM-CROSS-OWNER"))
                    .hasMessageContaining("claim_cases_tenant_owner_fk");
        }
    }

    private Connection openConnection() throws Exception {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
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

    private UUID insertShipment(Connection connection, UUID tenantId, String carrier, String trackingNumber)
            throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into shipments (tenant_id, carrier, tracking_number, created_at, updated_at)
                values (?, ?, ?, now(), now()) returning id
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, carrier);
            statement.setString(3, trackingNumber);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private UUID insertTenantUser(Connection connection, UUID tenantId, String email) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into tenant_users (tenant_id, email, display_name, role, created_at, updated_at)
                values (?, ?, 'Owner User', 'agent', now(), now()) returning id
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, email);
            try (var rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private void insertEvent(Connection connection, UUID tenantId, UUID shipmentId, String dedupKey) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into shipment_events (
                    tenant_id, shipment_id, carrier, status, occurred_at, payload, dedup_key, created_at, updated_at
                ) values (?, ?, 'dhl', 'exception', now(), '{}'::jsonb, ?, now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, shipmentId);
            statement.setString(3, dedupKey);
            statement.executeUpdate();
        }
    }

    private void insertClaimCase(Connection connection, UUID tenantId, UUID shipmentId, UUID ownerUserId,
            String claimNumber) throws Exception {
        try (var statement = connection.prepareStatement("""
                insert into claim_cases (
                    tenant_id, shipment_id, owner_user_id, claim_number, case_type, currency,
                    summary, created_at, updated_at
                ) values (?, ?, ?, ?, 'delivery_exception', 'USD', 'Cross tenant check', now(), now())
                """)) {
            statement.setObject(1, tenantId);
            statement.setObject(2, shipmentId);
            statement.setObject(3, ownerUserId);
            statement.setString(4, claimNumber);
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
