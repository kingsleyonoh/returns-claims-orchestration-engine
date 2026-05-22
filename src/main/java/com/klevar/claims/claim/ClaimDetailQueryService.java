package com.klevar.claims.claim;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.carrier.CarrierClaimPolicy;
import com.klevar.claims.carrier.CarrierClaimPolicyRegistry;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.evidence.EvidenceChecklist;
import com.klevar.claims.evidence.EvidenceChecklistItem;
import com.klevar.claims.evidence.EvidenceCompleteness;
import com.klevar.claims.evidence.EvidenceItem;
import com.klevar.claims.evidence.EvidenceList;
import com.klevar.claims.export.CarrierExport;
import com.klevar.claims.resolution.ResolutionAction;

@Service
public class ClaimDetailQueryService {

    private static final int FIRST_PAINT_ROW_LIMIT = 75;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final CarrierClaimPolicyRegistry policyRegistry;
    private final ClaimDetailSqlBuilder sqlBuilder = new ClaimDetailSqlBuilder();

    public ClaimDetailQueryService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper,
            CarrierClaimPolicyRegistry policyRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.policyRegistry = policyRegistry;
    }

    public ClaimDetail detail(TenantContext tenantContext, UUID claimId) {
        requireTenant(tenantContext);
        if (claimId == null) {
            throw new IllegalArgumentException("claimId is required");
        }
        return jdbcTemplate.query(detailSql(), (rs, rowNum) -> mapDetail(rs), tenantContext.tenantId(), claimId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Claim was not found for tenant"));
    }

    String detailSql() {
        return sqlBuilder.build(FIRST_PAINT_ROW_LIMIT);
    }

    private ClaimDetail mapDetail(ResultSet rs) throws SQLException {
        ClaimCase claim = mapClaim(rs);
        List<EvidenceItem> evidenceItems = evidenceItems(rs.getString("evidence_items"));
        List<String> evidenceTypes = evidenceTypes(rs.getString("evidence_types"));
        List<ResolutionAction> actions = actions(rs.getString("actions"));
        List<CarrierExport> exports = exports(rs.getString("exports"));
        List<ClaimTimelineService.TimelineEvent> auditEvents = timelineEvents(rs.getString("audit_events"));
        List<ClaimTimelineService.TimelineEvent> timeline = firstPaintRows(
                timeline(rs, auditEvents, evidenceItems, actions, exports));
        int evidenceTotalCount = rs.getInt("evidence_total_count");
        int actionsTotalCount = rs.getInt("actions_total_count");
        int exportsTotalCount = rs.getInt("exports_total_count");
        int auditTotalCount = rs.getInt("audit_total_count");
        int shipmentEventsTotalCount = rs.getInt("shipment_events_total_count");
        int timelineTotalCount = evidenceTotalCount + actionsTotalCount + exportsTotalCount
                + auditTotalCount + shipmentEventsTotalCount;
        return new ClaimDetail(claim, evidenceList(claim, rs.getString("carrier"), evidenceItems, evidenceTypes),
                actions, exports, auditEvents, timeline, evidenceTotalCount, actionsTotalCount, exportsTotalCount,
                auditTotalCount, timelineTotalCount);
    }

    private ClaimCase mapClaim(ResultSet rs) throws SQLException {
        return new ClaimCase(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("shipment_id", UUID.class), rs.getString("claim_number"), rs.getString("case_type"),
                rs.getString("status"), rs.getString("priority"), rs.getObject("owner_user_id", UUID.class),
                instant(rs, "carrier_deadline_at"), instant(rs, "customer_deadline_at"),
                rs.getBigDecimal("estimated_amount"), rs.getBigDecimal("refund_amount"),
                rs.getBigDecimal("reimbursement_amount"), rs.getString("currency"), rs.getString("summary"),
                rs.getString("classification"), rs.getString("resolution_summary"), instant(rs, "created_at"),
                instant(rs, "updated_at"));
    }

    private EvidenceList evidenceList(ClaimCase claim, String carrier, List<EvidenceItem> items,
            List<String> evidenceTypes) {
        List<String> required = requiredEvidenceTypes(carrier, claim.caseType(), claim.classification());
        List<EvidenceChecklistItem> checklist = required.stream()
                .map(type -> new EvidenceChecklistItem(type, evidenceTypes.contains(type)))
                .toList();
        long attached = checklist.stream().filter(EvidenceChecklistItem::attached).count();
        int score = required.isEmpty() ? 100 : (int) ((attached * 100) / required.size());
        return new EvidenceList(claim.id(), items, new EvidenceChecklist(required, checklist),
                new EvidenceCompleteness(required.size(), Math.toIntExact(attached), score));
    }

    private List<String> requiredEvidenceTypes(String carrier, String caseType, String classification) {
        try {
            CarrierClaimPolicy policy = policyRegistry.register(carrier, caseType);
            return policy.requiredEvidenceTypes();
        } catch (IllegalArgumentException ex) {
            return checklistFromClassification(classification);
        }
    }

    private List<String> checklistFromClassification(String classification) {
        JsonNode checklist = readJson(classification).get("evidenceChecklist");
        if (checklist == null || !checklist.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>();
        checklist.forEach(item -> values.add(normalize(item.asText())));
        return values.stream().filter(value -> !value.isBlank()).toList();
    }

    private List<ClaimTimelineService.TimelineEvent> timeline(ResultSet rs,
            List<ClaimTimelineService.TimelineEvent> auditEvents, List<EvidenceItem> evidenceItems,
            List<ResolutionAction> actions, List<CarrierExport> exports) throws SQLException {
        List<ClaimTimelineService.TimelineEvent> events = new ArrayList<>();
        events.addAll(auditEvents);
        events.addAll(timelineEvents(rs.getString("shipment_events")));
        evidenceItems.forEach(item -> events.add(new ClaimTimelineService.TimelineEvent(item.id(), "evidence",
                item.evidenceType(), item.capturedAt() == null ? item.createdAt() : item.capturedAt(),
                evidencePayload(item))));
        actions.forEach(action -> events.add(new ClaimTimelineService.TimelineEvent(action.id(),
                "resolution_action", action.actionType() + ":" + action.status(), action.createdAt(),
                readJson(action.payload()))));
        exports.forEach(export -> events.add(new ClaimTimelineService.TimelineEvent(export.id(), "carrier_export",
                export.format() + ":" + export.status(), export.createdAt(), readJson(export.payloadSnapshot()))));
        return events.stream()
                .sorted(Comparator.comparing(ClaimTimelineService.TimelineEvent::occurredAt).reversed()
                        .thenComparing(event -> event.id().toString()))
                .toList();
    }

    private JsonNode evidencePayload(EvidenceItem item) {
        JsonNode payload = readJson(item.payload()).deepCopy();
        if (payload.isObject()) {
            ((com.fasterxml.jackson.databind.node.ObjectNode) payload).put("title", item.title());
        }
        return payload;
    }

    private List<ClaimTimelineService.TimelineEvent> timelineEvents(String json) {
        List<ClaimTimelineService.TimelineEvent> events = new ArrayList<>();
        readArray(json).forEach(node -> events.add(new ClaimTimelineService.TimelineEvent(
                uuid(node, "id"), text(node, "type"), text(node, "action"), instant(node.get("occurredAt")),
                node.path("payload"))));
        return events;
    }

    private List<EvidenceItem> evidenceItems(String json) {
        List<EvidenceItem> items = new ArrayList<>();
        readArray(json).forEach(node -> items.add(new EvidenceItem(uuid(node, "id"), uuid(node, "tenantId"),
                uuid(node, "caseId"), text(node, "evidenceType"), text(node, "title"), nullableText(node, "storageRef"),
                nullableText(node, "contentHash"), nullableInstant(node, "capturedAt"),
                node.path("payload").toString(), instant(node.get("createdAt")), instant(node.get("updatedAt")))));
        return items;
    }

    private List<String> evidenceTypes(String json) {
        List<String> types = new ArrayList<>();
        readArray(json).forEach(node -> types.add(node.asText()));
        return types;
    }

    private List<ResolutionAction> actions(String json) {
        List<ResolutionAction> actions = new ArrayList<>();
        readArray(json).forEach(node -> actions.add(new ResolutionAction(uuid(node, "id"), uuid(node, "tenantId"),
                uuid(node, "caseId"), text(node, "actionType"), text(node, "status"), text(node, "idempotencyKey"),
                node.path("payload").toString(), node.path("result").toString(), nullableInstant(node, "runAfter"),
                instant(node.get("createdAt")), instant(node.get("updatedAt")))));
        return actions;
    }

    private List<CarrierExport> exports(String json) {
        List<CarrierExport> exports = new ArrayList<>();
        readArray(json).forEach(node -> exports.add(new CarrierExport(uuid(node, "id"), uuid(node, "tenantId"),
                uuid(node, "caseId"), text(node, "carrier"), text(node, "format"), text(node, "status"),
                nullableText(node, "filePath"), node.path("payloadSnapshot").toString(),
                nullableInstant(node, "submittedAt"), nullableText(node, "failureReason"),
                instant(node.get("createdAt")), instant(node.get("updatedAt")))));
        return exports;
    }

    private List<JsonNode> readArray(String json) {
        JsonNode node = readJson(json);
        if (!node.isArray()) {
            return List.of();
        }
        List<JsonNode> values = new ArrayList<>();
        node.forEach(values::add);
        return values;
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored claim detail JSON is invalid");
        }
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asText();
    }

    private static String nullableText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(text(node, field));
    }

    private static Instant nullableInstant(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : instant(value);
    }

    private static Instant instant(JsonNode node) {
        String value = node.asText();
        try {
            return Instant.parse(value);
        } catch (Exception instantFailure) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (Exception offsetFailure) {
                return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
            }
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column) == null ? null : rs.getTimestamp(column).toInstant();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    private static <T> List<T> firstPaintRows(List<T> rows) {
        return rows.size() <= FIRST_PAINT_ROW_LIMIT ? rows : rows.subList(0, FIRST_PAINT_ROW_LIMIT);
    }

    public record ClaimDetail(ClaimCase claim, EvidenceList evidence, List<ResolutionAction> actions,
            List<CarrierExport> exports, List<ClaimTimelineService.TimelineEvent> auditEvents,
            List<ClaimTimelineService.TimelineEvent> timelineEvents, int evidenceTotalCount,
            int actionsTotalCount, int exportsTotalCount, int auditTotalCount, int timelineTotalCount) {
    }
}
