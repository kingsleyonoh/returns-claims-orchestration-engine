package com.klevar.claims.demo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.klevar.claims.tenant.ApiKeyService;

public class DemoSeedService {

    private final Clock clock;

    public DemoSeedService(Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.clock = clock;
    }

    public DemoSeedResult seed(Connection connection, DemoSeedConfiguration configuration) throws Exception {
        if (connection == null) {
            throw new IllegalArgumentException("connection is required");
        }
        if (configuration == null) {
            throw new IllegalArgumentException("configuration is required");
        }
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            Instant now = Instant.now(clock);
            TenantSeed tenantSeed = seedTenant(connection, configuration, now);
            UUID adminUserId = seedAdminUser(connection, configuration, tenantSeed.tenantId(), now);
            int carriers = seedCarriers(connection, tenantSeed.tenantId(), now);
            boolean futureTablesAvailable = tableExists(connection, "shipments")
                    && tableExists(connection, "claim_cases");
            int shipments = 0;
            int claims = 0;
            if (futureTablesAvailable) {
                Map<String, UUID> shipmentIds = seedShipments(connection, tenantSeed.tenantId(), now);
                shipments = shipmentIds.size();
                claims = seedClaimCases(connection, tenantSeed.tenantId(), adminUserId, shipmentIds,
                        configuration.currency(), now);
            }
            connection.commit();
            return new DemoSeedResult(tenantSeed.tenantId(), adminUserId, tenantSeed.created(),
                    carriers, shipments, claims, futureTablesAvailable);
        } catch (Exception ex) {
            connection.rollback();
            throw ex;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }

    private TenantSeed seedTenant(Connection connection, DemoSeedConfiguration configuration, Instant now)
            throws Exception {
        UUID existing = lookupTenantId(connection, configuration.tenantSlug());
        if (existing != null) {
            return new TenantSeed(existing, false);
        }
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into tenants (
                    slug, display_name, legal_name, api_key_hash, timezone, default_currency,
                    self_registration_source, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, 'demo-seed', ?, ?)
                returning id
                """)) {
            statement.setString(1, configuration.tenantSlug());
            statement.setString(2, configuration.tenantDisplayName());
            statement.setString(3, configuration.tenantLegalName());
            statement.setString(4, ApiKeyService.hash(configuration.rawApiKey(), configuration.apiKeyPepper()));
            statement.setString(5, configuration.timezone());
            statement.setString(6, configuration.currency());
            statement.setTimestamp(7, Timestamp.from(now));
            statement.setTimestamp(8, Timestamp.from(now));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return new TenantSeed(rows.getObject("id", UUID.class), true);
            }
        }
    }

    private UUID seedAdminUser(Connection connection, DemoSeedConfiguration configuration, UUID tenantId, Instant now)
            throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into tenant_users (
                    tenant_id, email, display_name, role, password_hash, created_at, updated_at
                ) values (?, ?, ?, 'admin', 'demo-password-hash-placeholder', ?, ?)
                on conflict (tenant_id, email) do update set
                    display_name = excluded.display_name,
                    role = excluded.role,
                    updated_at = excluded.updated_at
                returning id
                """)) {
            statement.setObject(1, tenantId);
            statement.setString(2, configuration.adminEmail());
            statement.setString(3, configuration.adminDisplayName());
            statement.setTimestamp(4, Timestamp.from(now));
            statement.setTimestamp(5, Timestamp.from(now));
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getObject("id", UUID.class);
            }
        }
    }

    private int seedCarriers(Connection connection, UUID tenantId, Instant now) throws Exception {
        int count = 0;
        for (DemoSeedData.CarrierSeed carrier : DemoSeedData.CARRIERS) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    insert into carrier_accounts (
                        tenant_id, carrier, display_name, claim_deadline_days,
                        evidence_requirements, export_format, enabled, created_at, updated_at
                    ) values (?, ?, ?, ?, ?::jsonb, ?, true, ?, ?)
                    on conflict (tenant_id, carrier, display_name) do update set
                        claim_deadline_days = excluded.claim_deadline_days,
                        evidence_requirements = excluded.evidence_requirements,
                        export_format = excluded.export_format,
                        enabled = true,
                        updated_at = excluded.updated_at
                    """)) {
                statement.setObject(1, tenantId);
                statement.setString(2, carrier.carrier());
                statement.setString(3, carrier.displayName());
                statement.setInt(4, carrier.deadlineDays());
                statement.setString(5, carrier.evidenceRequirements());
                statement.setString(6, carrier.exportFormat());
                statement.setTimestamp(7, Timestamp.from(now));
                statement.setTimestamp(8, Timestamp.from(now));
                statement.executeUpdate();
                count++;
            }
        }
        return count;
    }

    private Map<String, UUID> seedShipments(Connection connection, UUID tenantId, Instant now) throws Exception {
        Map<String, UUID> shipmentIds = new HashMap<>();
        for (DemoSeedData.ShipmentSeed shipment : DemoSeedData.SHIPMENTS) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    insert into shipments (
                        tenant_id, external_shipment_id, tracking_number, carrier, order_reference,
                        current_status, recipient_snapshot, delivery_address_snapshot, metadata,
                        last_event_at, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, ?, ?, ?)
                    on conflict (tenant_id, carrier, tracking_number) do update set
                        current_status = excluded.current_status,
                        last_event_at = excluded.last_event_at,
                        updated_at = excluded.updated_at
                    returning id
                    """)) {
                statement.setObject(1, tenantId);
                statement.setString(2, shipment.externalId());
                statement.setString(3, shipment.trackingNumber());
                statement.setString(4, shipment.carrier());
                statement.setString(5, shipment.orderReference());
                statement.setString(6, shipment.status());
                statement.setTimestamp(7, Timestamp.from(now));
                statement.setTimestamp(8, Timestamp.from(now));
                statement.setTimestamp(9, Timestamp.from(now));
                try (ResultSet rows = statement.executeQuery()) {
                    rows.next();
                    shipmentIds.put(shipment.trackingNumber(), rows.getObject("id", UUID.class));
                }
            }
        }
        return shipmentIds;
    }

    private int seedClaimCases(Connection connection, UUID tenantId, UUID adminUserId,
            Map<String, UUID> shipmentIds, String currency, Instant now) throws Exception {
        int count = 0;
        for (DemoSeedData.ClaimCaseSeed claim : DemoSeedData.CLAIM_CASES) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    insert into claim_cases (
                        tenant_id, shipment_id, claim_number, case_type, status, priority,
                        owner_user_id, estimated_amount, currency, summary, classification,
                        created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
                    on conflict (tenant_id, claim_number) do update set
                        status = excluded.status,
                        priority = excluded.priority,
                        classification = excluded.classification,
                        updated_at = excluded.updated_at
                    """)) {
                statement.setObject(1, tenantId);
                statement.setObject(2, shipmentIds.get(claim.trackingNumber()));
                statement.setString(3, claim.claimNumber());
                statement.setString(4, claim.caseType());
                statement.setString(5, claim.status());
                statement.setString(6, claim.priority());
                statement.setObject(7, adminUserId);
                statement.setBigDecimal(8, claim.estimatedAmount());
                statement.setString(9, currency);
                statement.setString(10, claim.summary());
                statement.setString(11, claim.classification());
                statement.setTimestamp(12, Timestamp.from(now));
                statement.setTimestamp(13, Timestamp.from(now));
                statement.executeUpdate();
                count++;
            }
        }
        return count;
    }

    private UUID lookupTenantId(Connection connection, String slug) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("select id from tenants where slug=?")) {
            statement.setString(1, slug);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getObject("id", UUID.class) : null;
            }
        }
    }

    private boolean tableExists(Connection connection, String tableName) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("""
                select exists (
                    select 1 from information_schema.tables
                    where table_schema='public' and table_name=?
                )
                """)) {
            statement.setString(1, tableName);
            try (ResultSet rows = statement.executeQuery()) {
                rows.next();
                return rows.getBoolean(1);
            }
        }
    }

    private record TenantSeed(UUID tenantId, boolean created) {
    }
}
