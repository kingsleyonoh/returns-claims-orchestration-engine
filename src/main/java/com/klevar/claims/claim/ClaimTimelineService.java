package com.klevar.claims.claim;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ClaimTimelineService {

    private final JdbcTemplate jdbcTemplate;
    private final ClaimQueryService queryService;
    private final ObjectMapper objectMapper;

    public ClaimTimelineService(JdbcTemplate jdbcTemplate, ClaimQueryService queryService, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.queryService = queryService;
        this.objectMapper = objectMapper;
    }

    public List<TimelineEvent> timeline(TenantContext tenantContext, UUID claimId) {
        ClaimCase claim = queryService.get(tenantContext, claimId);
        List<TimelineEvent> events = new ArrayList<>();
        events.addAll(auditEvents(tenantContext, claimId));
        if (claim.shipmentId() != null) {
            events.addAll(shipmentEvents(tenantContext, claim.shipmentId()));
        }
        return events.stream()
                .sorted(Comparator.comparing(TimelineEvent::occurredAt).reversed()
                        .thenComparing(event -> event.id().toString()))
                .toList();
    }

    private List<TimelineEvent> auditEvents(TenantContext tenantContext, UUID claimId) {
        return jdbcTemplate.query("""
                select id, action, after_state::text, created_at
                from audit_log
                where tenant_id = ? and entity_type = 'claim_case' and entity_id = ?
                order by created_at desc
                """, (rs, rowNum) -> new TimelineEvent(
                rs.getObject("id", UUID.class),
                "audit",
                rs.getString("action"),
                rs.getTimestamp("created_at").toInstant(),
                readJson(rs.getString("after_state"))), tenantContext.tenantId(), claimId);
    }

    private List<TimelineEvent> shipmentEvents(TenantContext tenantContext, UUID shipmentId) {
        return jdbcTemplate.query("""
                select id, status, payload::text, occurred_at
                from shipment_events
                where tenant_id = ? and shipment_id = ?
                order by occurred_at desc, created_at desc
                """, (rs, rowNum) -> new TimelineEvent(
                rs.getObject("id", UUID.class),
                "shipment_event",
                rs.getString("status"),
                rs.getTimestamp("occurred_at").toInstant(),
                readJson(rs.getString("payload"))), tenantContext.tenantId(), shipmentId);
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored timeline JSON is invalid");
        }
    }

    public record TimelineEvent(UUID id, String type, String action, Instant occurredAt, JsonNode payload) {
    }
}
