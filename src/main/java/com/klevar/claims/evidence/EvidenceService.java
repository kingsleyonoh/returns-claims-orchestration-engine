package com.klevar.claims.evidence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.carrier.CarrierClaimPolicy;
import com.klevar.claims.carrier.CarrierClaimPolicyRegistry;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class EvidenceService {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final CarrierClaimPolicyRegistry policyRegistry;
    private final EvidenceFileStorage fileStorage;

    public EvidenceService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock,
            CarrierClaimPolicyRegistry policyRegistry, EvidenceFileStorage fileStorage) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.policyRegistry = policyRegistry;
        this.fileStorage = fileStorage;
    }

    public EvidenceList listForClaim(TenantContext tenantContext, UUID claimId) {
        ClaimEvidenceContext claim = claimContext(tenantContext, claimId);
        List<EvidenceItem> items = items(tenantContext, claimId);
        List<String> required = requiredEvidenceTypes(claim);
        return new EvidenceList(claimId, items, checklist(required, items), EvidenceCompleteness.from(required, items));
    }

    public EvidenceItem get(TenantContext tenantContext, UUID evidenceId) {
        requireTenant(tenantContext);
        if (evidenceId == null) {
            throw new IllegalArgumentException("id is required");
        }
        return jdbcTemplate.query(baseSql() + " where tenant_id = ? and id = ?", (rs, rowNum) -> map(rs),
                tenantContext.tenantId(), evidenceId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Evidence item was not found for tenant"));
    }

    @Transactional
    public EvidenceItem create(TenantContext tenantContext, UUID claimId, CreateEvidenceCommand command) {
        ClaimEvidenceContext claim = claimContext(tenantContext, claimId);
        EvidenceValues values = EvidenceValues.from(command, objectMapper);
        EvidenceFileStorage.StoredEvidenceFile stored = storeFileIfPresent(tenantContext.tenantId(), claim.id(), values);
        String payload = addFileMetadata(values.payload(), stored);
        Instant now = Instant.now(clock);
        UUID id = jdbcTemplate.queryForObject("""
                insert into evidence_items (
                    tenant_id, case_id, evidence_type, title, storage_ref, content_hash,
                    captured_at, payload, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?) returning id
                """, UUID.class, tenantContext.tenantId(), claim.id(), values.evidenceType(), values.title(),
                stored == null ? null : stored.storageRef(), stored == null ? null : stored.sha256(),
                timestamp(values.capturedAt()), payload, Timestamp.from(now), Timestamp.from(now));
        return get(tenantContext, id);
    }

    @Transactional
    public void delete(TenantContext tenantContext, UUID evidenceId) {
        EvidenceItem item = get(tenantContext, evidenceId);
        int deleted = jdbcTemplate.update("delete from evidence_items where tenant_id = ? and id = ?",
                tenantContext.tenantId(), item.id());
        if (deleted != 1) {
            throw new TenantResourceNotFoundException("Evidence item was not found for tenant");
        }
        fileStorage.delete(tenantContext.tenantId(), item.storageRef());
    }

    private EvidenceFileStorage.StoredEvidenceFile storeFileIfPresent(UUID tenantId, UUID caseId, EvidenceValues values) {
        EvidenceFileStorage.StoreEvidenceFileCommand file = EvidenceFileUpload.from(values);
        return file == null ? null : fileStorage.store(tenantId, caseId, file);
    }
    private String addFileMetadata(String payload, EvidenceFileStorage.StoredEvidenceFile stored) {
        if (stored == null) {
            return payload;
        }
        try {
            ObjectNode node = (ObjectNode) objectMapper.readTree(payload);
            ObjectNode file = node.putObject("_file");
            file.put("fileName", stored.fileName());
            file.put("contentType", stored.contentType());
            file.put("storageProvider", stored.provider());
            file.put("storageBucket", stored.bucket());
            file.put("storageKey", stored.key());
            file.put("byteSize", stored.byteSize());
            return node.toString();
        } catch (Exception ex) {
            throw new IllegalArgumentException("payload must be a JSON object");
        }
    }
    private ClaimEvidenceContext claimContext(TenantContext tenantContext, UUID claimId) {
        requireTenant(tenantContext);
        if (claimId == null) {
            throw new IllegalArgumentException("claimId is required");
        }
        return jdbcTemplate.query("""
                select c.id, c.case_type, c.classification::text, coalesce(s.carrier, 'manual') as carrier
                from claim_cases c
                left join shipments s on s.tenant_id = c.tenant_id and s.id = c.shipment_id
                where c.tenant_id = ? and c.id = ?
                """, (rs, rowNum) -> new ClaimEvidenceContext(rs.getObject("id", UUID.class),
                rs.getString("carrier"), rs.getString("case_type"), rs.getString("classification")),
                tenantContext.tenantId(), claimId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Claim was not found for tenant"));
    }

    static final int DEFAULT_LIST_LIMIT = 500;

    private List<EvidenceItem> items(TenantContext tenantContext, UUID claimId) {
        return jdbcTemplate.query(
                baseSql() + " where tenant_id = ? and case_id = ? order by created_at asc limit ?",
                (rs, rowNum) -> map(rs), tenantContext.tenantId(), claimId, DEFAULT_LIST_LIMIT);
    }

    private List<String> requiredEvidenceTypes(ClaimEvidenceContext claim) {
        try {
            CarrierClaimPolicy policy = policyRegistry.register(claim.carrier(), claim.caseType());
            return policy.requiredEvidenceTypes();
        } catch (IllegalArgumentException ex) {
            return checklistFromClassification(claim.classification());
        }
    }

    private List<String> checklistFromClassification(String classification) {
        try {
            JsonNode node = objectMapper.readTree(classification == null ? "{}" : classification);
            JsonNode checklist = node.get("evidenceChecklist");
            if (checklist == null || !checklist.isArray()) {
                return List.of();
            }
            List<String> values = new ArrayList<>();
            checklist.forEach(item -> values.add(normalize(item.asText())));
            return values.stream().filter(value -> !value.isBlank()).toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private EvidenceChecklist checklist(List<String> requiredTypes, List<EvidenceItem> items) {
        List<EvidenceChecklistItem> checklistItems = requiredTypes.stream()
                .map(type -> new EvidenceChecklistItem(type, items.stream().anyMatch(item -> type.equals(item.evidenceType()))))
                .toList();
        return new EvidenceChecklist(requiredTypes, checklistItems);
    }

    private static String baseSql() {
        return """
                select id, tenant_id, case_id, evidence_type, title, storage_ref, content_hash,
                       captured_at, payload::text, created_at, updated_at
                from evidence_items
                """;
    }

    private static EvidenceItem map(ResultSet rs) throws SQLException {
        return new EvidenceItem(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("case_id", UUID.class), rs.getString("evidence_type"), rs.getString("title"),
                rs.getString("storage_ref"), rs.getString("content_hash"), instant(rs, "captured_at"),
                rs.getString("payload"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    private record ClaimEvidenceContext(UUID id, String carrier, String caseType, String classification) {
    }

}
