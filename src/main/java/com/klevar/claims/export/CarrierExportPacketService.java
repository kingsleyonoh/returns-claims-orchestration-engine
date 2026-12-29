package com.klevar.claims.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class CarrierExportPacketService {

    static final int MAX_PACKET_ITEMS = 500;

    private final JdbcTemplate jdbcTemplate;
    private final CarrierExportCsvBuilder csvBuilder;
    private final StoragePathResolver storagePathResolver;
    private final ObjectMapper objectMapper;

    public CarrierExportPacketService(JdbcTemplate jdbcTemplate, CarrierExportCsvBuilder csvBuilder,
            StoragePathResolver storagePathResolver, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.csvBuilder = csvBuilder;
        this.storagePathResolver = storagePathResolver;
        this.objectMapper = objectMapper;
    }

    public JsonNode buildSnapshot(TenantContext tenantContext, ClaimCase claim) {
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

    public Path writePacket(UUID tenantId, UUID exportId, String format, JsonNode snapshot) throws IOException {
        Path path = storagePathResolver.resolveTenantPath(tenantId, StorageCategory.EXPORTS,
                exportId + "." + format);
        Files.createDirectories(path.getParent());
        String content = "csv".equals(format) ? csvBuilder.csv(snapshot)
                : objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(snapshot);
        Files.writeString(path, content);
        return path;
    }

    public Path resolveContainedExportPath(UUID tenantId, String filePath) {
        return resolveContainedExportPath(
                tenantId, filePath, Files::isSymbolicLink, CarrierExportPacketService::toRealPathOrNotFound);
    }

    Path resolveContainedExportPath(UUID tenantId, String filePath,
            Predicate<Path> symlinkCheck, UnaryOperator<Path> realPathResolver) {
        if (tenantId == null || filePath == null || filePath.isBlank()) {
            throw new IllegalArgumentException("Export packet is not available for download");
        }
        Path storageRoot = storagePathResolver.storageRoot().toAbsolutePath().normalize();
        Path tenantExportsRoot = storageRoot
                .resolve("tenants")
                .resolve(tenantId.toString())
                .resolve(StorageCategory.EXPORTS.pathSegment())
                .normalize();
        Path candidate = Path.of(filePath).toAbsolutePath().normalize();
        if (!candidate.startsWith(tenantExportsRoot) || candidate.equals(tenantExportsRoot)) {
            throw new IllegalArgumentException("Export packet path is outside tenant storage root");
        }
        if (symlinkCheck.test(storageRoot)) {
            throw new IllegalArgumentException("Export packet path is outside tenant storage root");
        }
        Path current = storageRoot;
        for (Path part : storageRoot.relativize(candidate)) {
            current = current.resolve(part);
            if (symlinkCheck.test(current)) {
                throw new IllegalArgumentException("Export packet path is outside tenant storage root");
            }
        }
        Path realStorageRoot = realPathResolver.apply(storageRoot);
        Path expectedRealRoot = realStorageRoot
                .resolve("tenants")
                .resolve(tenantId.toString())
                .resolve(StorageCategory.EXPORTS.pathSegment())
                .normalize();
        Path realRoot = realPathResolver.apply(tenantExportsRoot);
        if (!realRoot.equals(expectedRealRoot)) {
            throw new IllegalArgumentException("Export packet path is outside tenant storage root");
        }
        Path realCandidate = realPathResolver.apply(candidate);
        if (!realCandidate.startsWith(realRoot) || realCandidate.equals(realRoot)) {
            throw new IllegalArgumentException("Export packet path is outside tenant storage root");
        }
        return realCandidate;
    }

    private static Path toRealPathOrNotFound(Path path) {
        try {
            return path.toRealPath();
        } catch (NoSuchFileException ex) {
            throw new TenantResourceNotFoundException("Export packet file is missing");
        } catch (IOException ex) {
            throw new IllegalArgumentException("Export packet path cannot be resolved");
        }
    }

    public String carrierFor(TenantContext tenantContext, ClaimCase claim) {
        return shipment(tenantContext, claim.shipmentId()).carrier();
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
                limit ?
                """, rs -> {
            ObjectNode node = array.addObject();
            node.put("sourceEventId", rs.getString("source_event_id"));
            node.put("status", rs.getString("status"));
            node.put("occurredAt", rs.getTimestamp("occurred_at").toInstant().toString());
            node.set("payload", readJson(rs.getString("payload")));
        }, tenantContext.tenantId(), shipmentId, MAX_PACKET_ITEMS);
        return array;
    }

    private ArrayNode evidenceManifest(TenantContext tenantContext, UUID claimId) {
        ArrayNode array = objectMapper.createArrayNode();
        jdbcTemplate.query("""
                select evidence_type, title, storage_ref, content_hash, captured_at, payload::text
                from evidence_items
                where tenant_id=? and case_id=?
                order by created_at asc
                limit ?
                """, rs -> {
            ObjectNode node = array.addObject();
            node.put("evidenceType", rs.getString("evidence_type"));
            node.put("title", rs.getString("title"));
            node.put("storageRef", rs.getString("storage_ref"));
            node.put("contentHash", rs.getString("content_hash"));
            Timestamp capturedAt = rs.getTimestamp("captured_at");
            node.put("capturedAt", capturedAt == null ? null : capturedAt.toInstant().toString());
            node.set("payload", readJson(rs.getString("payload")));
        }, tenantContext.tenantId(), claimId, MAX_PACKET_ITEMS);
        return array;
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored JSON is invalid");
        }
    }

    private static void putAmount(ObjectNode node, String name, java.math.BigDecimal value) {
        if (value == null) {
            node.putNull(name);
        } else {
            node.put(name, value);
        }
    }

    private record ShipmentSnapshot(UUID id, String carrier, String trackingNumber,
            String orderReference, String currentStatus) {
    }
}
