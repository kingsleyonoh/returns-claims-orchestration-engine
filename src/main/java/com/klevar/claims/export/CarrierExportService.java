package com.klevar.claims.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class CarrierExportService {

    private final JdbcTemplate jdbcTemplate;
    private final ClaimQueryService claimQueryService;
    private final CarrierExportCsvBuilder csvBuilder;
    private final StoragePathResolver storagePathResolver;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CarrierExportService(JdbcTemplate jdbcTemplate, ClaimQueryService claimQueryService,
            CarrierExportCsvBuilder csvBuilder, StoragePathResolver storagePathResolver,
            ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.claimQueryService = claimQueryService;
        this.csvBuilder = csvBuilder;
        this.storagePathResolver = storagePathResolver;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public CarrierExport generate(TenantContext tenantContext, UUID claimId, String requestedFormat) {
        requireTenant(tenantContext);
        String format = normalizeFormat(requestedFormat);
        ClaimCase claim = claimQueryService.get(tenantContext, claimId);
        JsonNode snapshot = buildSnapshot(tenantContext, claim);
        String snapshotText = snapshot.toString();
        UUID exportId = insertQueued(tenantContext, claim.id(), snapshot.path("carrier").asText(), format, snapshotText);
        try {
            Path path = writePacket(tenantContext.tenantId(), exportId, format, snapshot);
            markGenerated(tenantContext, exportId, path);
        } catch (IOException | RuntimeException ex) {
            markFailed(tenantContext, exportId, "Could not write export packet: " + safeMessage(ex));
        }
        return get(tenantContext, exportId);
    }

    public List<CarrierExport> listForClaim(TenantContext tenantContext, UUID claimId) {
        requireTenant(tenantContext);
        claimQueryService.get(tenantContext, claimId);
        return jdbcTemplate.query(sql() + " where tenant_id = ? and case_id = ? order by created_at asc",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), claimId);
    }

    CarrierExport get(TenantContext tenantContext, UUID exportId) {
        return jdbcTemplate.query(sql() + " where tenant_id = ? and id = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), exportId).stream().findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Carrier export was not found for tenant"));
    }

    private UUID insertQueued(TenantContext tenantContext, UUID claimId, String carrier, String format, String snapshot) {
        Instant now = Instant.now(clock);
        return jdbcTemplate.queryForObject("""
                insert into carrier_exports (
                    tenant_id, case_id, carrier, format, status, payload_snapshot, created_at, updated_at
                ) values (?, ?, ?, ?, 'queued', ?::jsonb, ?, ?) returning id
                """, UUID.class, tenantContext.tenantId(), claimId, carrier, format, snapshot,
                Timestamp.from(now), Timestamp.from(now));
    }

    private Path writePacket(UUID tenantId, UUID exportId, String format, JsonNode snapshot) throws IOException {
        Path path = storagePathResolver.resolveTenantPath(tenantId, StorageCategory.EXPORTS,
                exportId + "." + format);
        Files.createDirectories(path.getParent());
        String content = "csv".equals(format) ? csvBuilder.csv(snapshot)
                : objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snapshot);
        Files.writeString(path, content);
        return path;
    }

    private void markGenerated(TenantContext tenantContext, UUID exportId, Path path) {
        jdbcTemplate.update("""
                update carrier_exports
                set status='generated', file_path=?, failure_reason=null, updated_at=?
                where tenant_id=? and id=? and status='queued'
                """, path.toString(), now(), tenantContext.tenantId(), exportId);
    }

    public void markFailed(TenantContext tenantContext, UUID exportId, String failureReason) {
        requireTenant(tenantContext);
        jdbcTemplate.update("""
                update carrier_exports
                set status='failed', failure_reason=?, file_path=null, updated_at=?
                where tenant_id=? and id=? and status in ('queued', 'generated')
                """, truncate(failureReason), now(), tenantContext.tenantId(), exportId);
    }

    private JsonNode buildSnapshot(TenantContext tenantContext, ClaimCase claim) {
        ObjectNode root = objectMapper.createObjectNode();
        ShipmentSnapshot shipment = shipment(tenantContext, claim.shipmentId());
        root.put("carrier", shipment.carrier());
        root.set("claim", claimNode(claim));
        root.set("shipment", shipmentNode(tenantContext, shipment));
        root.set("classification", readJson(claim.classification()));
        root.set("evidenceManifest", evidenceManifest(tenantContext, claim.id()));
        root.set("amounts", amountsNode(claim));
        root.set("tenantContact", tenantNode(tenantContext.tenantId()));
        return root;
    }

    private ObjectNode claimNode(ClaimCase claim) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("id", claim.id().toString());
        node.put("claimNumber", claim.claimNumber());
        node.put("caseType", claim.caseType());
        node.put("status", claim.status());
        node.put("priority", claim.priority());
        node.put("summary", claim.summary());
        return node;
    }

    private ObjectNode shipmentNode(TenantContext tenantContext, ShipmentSnapshot shipment) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("id", shipment.id() == null ? null : shipment.id().toString());
        node.put("trackingNumber", shipment.trackingNumber());
        node.put("orderReference", shipment.orderReference());
        node.put("currentStatus", shipment.currentStatus());
        node.set("timeline", timeline(tenantContext, shipment.id()));
        return node;
    }

    private ObjectNode amountsNode(ClaimCase claim) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("currency", claim.currency());
        putAmount(node, "estimatedAmount", claim.estimatedAmount());
        putAmount(node, "refundAmount", claim.refundAmount());
        putAmount(node, "reimbursementAmount", claim.reimbursementAmount());
        return node;
    }

    private ObjectNode tenantNode(UUID tenantId) {
        return jdbcTemplate.query("""
                select display_name, coalesce(legal_name, display_name) as legal_name,
                       (select email from tenant_users u where u.tenant_id=t.id and u.role='admin'
                        order by created_at asc limit 1) as contact_email
                from tenants t where id=?
                """, (rs, rowNum) -> {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("displayName", rs.getString("display_name"));
            node.put("legalName", rs.getString("legal_name"));
            node.put("contactEmail", rs.getString("contact_email"));
            return node;
        }, tenantId).stream().findFirst().orElseGet(objectMapper::createObjectNode);
    }

    private ShipmentSnapshot shipment(TenantContext tenantContext, UUID shipmentId) {
        if (shipmentId == null) {
            return new ShipmentSnapshot(null, "manual", "", null, "manual");
        }
        return jdbcTemplate.query("""
                select id, carrier, tracking_number, order_reference, current_status
                from shipments where tenant_id=? and id=?
                """, (rs, rowNum) -> new ShipmentSnapshot(rs.getObject("id", UUID.class), rs.getString("carrier"),
                rs.getString("tracking_number"), rs.getString("order_reference"), rs.getString("current_status")),
                tenantContext.tenantId(), shipmentId).stream().findFirst()
                .orElse(new ShipmentSnapshot(null, "manual", "", null, "manual"));
    }

    private ArrayNode timeline(TenantContext tenantContext, UUID shipmentId) {
        ArrayNode array = objectMapper.createArrayNode();
        if (shipmentId == null) {
            return array;
        }
        jdbcTemplate.query("""
                select source_event_id, status, occurred_at, payload::text
                from shipment_events
                where tenant_id=? and shipment_id=?
                order by occurred_at asc, created_at asc
                """, rs -> {
            ObjectNode node = array.addObject();
            node.put("sourceEventId", rs.getString("source_event_id"));
            node.put("status", rs.getString("status"));
            node.put("occurredAt", rs.getTimestamp("occurred_at").toInstant().toString());
            node.set("payload", readJson(rs.getString("payload")));
        }, tenantContext.tenantId(), shipmentId);
        return array;
    }

    private ArrayNode evidenceManifest(TenantContext tenantContext, UUID claimId) {
        ArrayNode array = objectMapper.createArrayNode();
        jdbcTemplate.query("""
                select evidence_type, title, storage_ref, content_hash, captured_at, payload::text
                from evidence_items
                where tenant_id=? and case_id=?
                order by created_at asc
                """, rs -> {
            ObjectNode node = array.addObject();
            node.put("evidenceType", rs.getString("evidence_type"));
            node.put("title", rs.getString("title"));
            node.put("storageRef", rs.getString("storage_ref"));
            node.put("contentHash", rs.getString("content_hash"));
            Timestamp capturedAt = rs.getTimestamp("captured_at");
            node.put("capturedAt", capturedAt == null ? null : capturedAt.toInstant().toString());
            node.set("payload", readJson(rs.getString("payload")));
        }, tenantContext.tenantId(), claimId);
        return array;
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored JSON is invalid");
        }
    }

    private static CarrierExport map(ResultSet rs) throws SQLException {
        return new CarrierExport(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("case_id", UUID.class), rs.getString("carrier"), rs.getString("format"),
                rs.getString("status"), rs.getString("file_path"), rs.getString("payload_snapshot"),
                instant(rs, "submitted_at"), rs.getString("failure_reason"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private static String sql() {
        return """
                select id, tenant_id, case_id, carrier, format, status, file_path,
                       payload_snapshot::text, submitted_at, failure_reason, created_at, updated_at
                from carrier_exports
                """;
    }

    private static String normalizeFormat(String value) {
        if (value == null || value.isBlank()) {
            return "csv";
        }
        String format = value.toLowerCase(Locale.ROOT).strip();
        if (!List.of("csv", "json").contains(format)) {
            throw new IllegalArgumentException("Unsupported carrier export format");
        }
        return format;
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }

    private static void putAmount(ObjectNode node, String name, java.math.BigDecimal value) {
        if (value == null) {
            node.putNull(name);
        } else {
            node.put(name, value);
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    private static String truncate(String reason) {
        String value = reason == null || reason.isBlank() ? "Export generation failed" : reason.strip();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    private static String safeMessage(Exception ex) {
        return ex.getMessage() == null || ex.getMessage().isBlank() ? ex.getClass().getSimpleName() : ex.getMessage();
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    private record ShipmentSnapshot(UUID id, String carrier, String trackingNumber,
            String orderReference, String currentStatus) {
    }
}
