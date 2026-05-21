package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;

import com.klevar.claims.claim.ClaimDetailQueryService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ClaimDetailPagePerformanceIntegrationTest extends ApiIntegrationTestSupport {

    private static final int DETAIL_ROWS_PER_COLLECTION = 250;
    private static final Duration DETAIL_PAGE_BUDGET = Duration.ofMillis(500);

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ClaimDetailQueryService detailQueryService;

    @Test
    void claimDetailFirstPaintQueryDoesNotMaterializeBulkHistoryRows() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claim-detail-first-paint-query");
        UUID claimId = createReturnClaim(tenant.apiKey(), "DETAIL-FIRST-PAINT", "First paint bounded summary");
        seedDetailRows(tenant.tenantId(), claimId, shipmentIdFor(tenant.tenantId(), claimId), "bounded");

        ClaimDetailQueryService.ClaimDetail detail = detailQueryService.detail(contextFor(tenant), claimId);

        assertThat(detail.evidence().items()).hasSize(75);
        assertThat(detail.actions()).hasSize(75);
        assertThat(detail.exports()).hasSize(75);
        assertThat(detail.auditEvents()).hasSize(75);
        assertThat(detail.timelineEvents()).hasSize(75);
        assertThat(detail.evidenceTotalCount()).isEqualTo(250);
        assertThat(detail.actionsTotalCount()).isEqualTo(250);
        assertThat(detail.exportsTotalCount()).isEqualTo(250);
        assertThat(detail.auditTotalCount()).isEqualTo(251);
        assertThat(detail.timelineTotalCount()).isEqualTo(1251);
    }

    @Test
    void claimDetailPageStaysUnderFiveHundredMillisecondsExcludingFileDownloads() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claim-detail-fast");
        TenantRegistrationResult otherTenant = registerTenant("claim-detail-fast-other");
        UUID claimId = createReturnClaim(tenant.apiKey(), "DETAIL-FAST-A", "Fast detail visible summary");
        UUID otherClaimId = createReturnClaim(otherTenant.apiKey(), "DETAIL-FAST-B", "Hidden tenant detail summary");
        UUID shipmentId = shipmentIdFor(tenant.tenantId(), claimId);
        UUID otherShipmentId = shipmentIdFor(otherTenant.tenantId(), otherClaimId);
        seedDetailRows(tenant.tenantId(), claimId, shipmentId, "visible");
        seedDetailRows(otherTenant.tenantId(), otherClaimId, otherShipmentId, "hidden");
        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenant)))
                .andExpect(status().isOk());

        Instant started = Instant.now();
        MvcResult result = mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenant)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Claim Detail")))
                .andExpect(content().string(containsString("Fast detail visible summary")))
                .andExpect(content().string(containsString("visible evidence 0001")))
                .andExpect(content().string(containsString("visible-action-0001")))
                .andExpect(content().string(containsString("visible audit 0250")))
                .andExpect(content().string(containsString("visible shipment 0250")))
                .andExpect(content().string(containsString("Showing first 75 of 250 attached evidence items")))
                .andExpect(content().string(containsString("Showing first 75 of 250 resolution actions")))
                .andExpect(content().string(containsString("Showing first 75 of 250 carrier exports")))
                .andExpect(content().string(containsString("Showing first 75 of 251 audit entries")))
                .andExpect(content().string(containsString("Showing first 75 of 1251 activity events")))
                .andExpect(content().string(not(containsString("visible evidence 0076"))))
                .andExpect(content().string(not(containsString("visible-action-0076"))))
                .andExpect(content().string(not(containsString("visible audit 0076"))))
                .andExpect(content().string(not(containsString("visible shipment 0175"))))
                .andExpect(content().string(not(containsString("Hidden tenant detail summary"))))
                .andReturn();

        Duration elapsed = Duration.between(started, Instant.now());
        assertThat(result.getResponse().getContentAsString()).contains("Completeness: 0%");
        assertThat(elapsed)
                .as("claim detail page first paint excluding file download")
                .isLessThan(DETAIL_PAGE_BUDGET);
    }

    @Test
    void claimDetailPageRejectsCrossTenantCaseWithoutRenderingBulkRows() throws Exception {
        TenantRegistrationResult owner = registerTenant("claim-detail-fast-owner");
        TenantRegistrationResult intruder = registerTenant("claim-detail-fast-intruder");
        UUID claimId = createReturnClaim(owner.apiKey(), "DETAIL-FAST-X", "Owner hidden bulk summary");
        seedDetailRows(owner.tenantId(), claimId, shipmentIdFor(owner.tenantId(), claimId), "owner-hidden");

        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(intruder)))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("Owner hidden bulk summary"))))
                .andExpect(content().string(not(containsString("owner-hidden evidence 0001"))));
    }

    private UUID createReturnClaim(String apiKey, String trackingNumber, String summary) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"returned","orderReference":"ORDER-%s"}
                                """.formatted(trackingNumber, trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"return_request","summary":"%s","classification":{"reason":"customer return"}}
                                """.formatted(shipmentId, summary)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }

    private UUID shipmentIdFor(UUID tenantId, UUID claimId) {
        return jdbcTemplate.queryForObject("""
                select shipment_id from claim_cases where tenant_id = ? and id = ?
                """, UUID.class, tenantId, claimId);
    }

    private void seedDetailRows(UUID tenantId, UUID claimId, UUID shipmentId, String prefix) {
        seedEvidenceRows(tenantId, claimId, prefix);
        seedActionRows(tenantId, claimId, prefix);
        seedExportRows(tenantId, claimId, prefix);
        seedAuditRows(tenantId, claimId, prefix);
        seedShipmentEventRows(tenantId, shipmentId, prefix);
    }

    private void seedEvidenceRows(UUID tenantId, UUID claimId, String prefix) {
        jdbcTemplate.update("""
                insert into evidence_items (tenant_id, case_id, evidence_type, title, storage_ref, payload, created_at, updated_at)
                select ?, ?, 'customer_message', ? || ' evidence ' || lpad(series::text, 4, '0'),
                       'local://' || ? || '/evidence/' || series,
                       jsonb_build_object('note', ? || ' evidence payload ' || lpad(series::text, 4, '0')),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second')
                from generate_series(1, ?) as series
                """, tenantId, claimId, prefix, prefix, prefix, DETAIL_ROWS_PER_COLLECTION);
    }

    private void seedActionRows(UUID tenantId, UUID claimId, String prefix) {
        jdbcTemplate.update("""
                insert into resolution_actions (tenant_id, case_id, action_type, status, idempotency_key, payload, result, created_at, updated_at)
                select ?, ?, 'file_carrier_claim', 'queued', ? || '-action-' || lpad(series::text, 4, '0'),
                       jsonb_build_object('note', ? || ' action payload ' || lpad(series::text, 4, '0')),
                       '{}'::jsonb,
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second')
                from generate_series(1, ?) as series
                """, tenantId, claimId, prefix, prefix, DETAIL_ROWS_PER_COLLECTION);
    }

    private void seedExportRows(UUID tenantId, UUID claimId, String prefix) {
        jdbcTemplate.update("""
                insert into carrier_exports (tenant_id, case_id, carrier, format, status, file_path, payload_snapshot, created_at, updated_at)
                select ?, ?, 'dhl', case when series % 2 = 0 then 'json' else 'csv' end, 'generated',
                       'exports/' || ? || '/' || series || '.json',
                       jsonb_build_object('note', ? || ' export payload ' || lpad(series::text, 4, '0')),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second')
                from generate_series(1, ?) as series
                """, tenantId, claimId, prefix, prefix, DETAIL_ROWS_PER_COLLECTION);
    }

    private void seedAuditRows(UUID tenantId, UUID claimId, String prefix) {
        jdbcTemplate.update("""
                insert into audit_log (tenant_id, actor_type, entity_type, entity_id, action, after_state, created_at, updated_at)
                select ?, 'system', 'claim_case', ?, ? || ' audit ' || lpad(series::text, 4, '0'),
                       jsonb_build_object('note', ? || ' audit payload ' || lpad(series::text, 4, '0')),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second')
                from generate_series(1, ?) as series
                """, tenantId, claimId, prefix, prefix, DETAIL_ROWS_PER_COLLECTION);
    }

    private void seedShipmentEventRows(UUID tenantId, UUID shipmentId, String prefix) {
        jdbcTemplate.update("""
                insert into shipment_events (tenant_id, shipment_id, source_event_id, carrier, status, occurred_at, payload, dedup_key, created_at, updated_at)
                select ?, ?, ? || '-shipment-source-' || lpad(series::text, 4, '0'), 'dhl', 'in_transit',
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       jsonb_build_object('note', ? || ' shipment ' || lpad(series::text, 4, '0')),
                       ? || '-shipment-dedup-' || lpad(series::text, 4, '0'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second'),
                       timestamp '2026-01-01 00:00:00+00' + (series * interval '1 second')
                from generate_series(1, ?) as series
                """, tenantId, shipmentId, prefix, prefix, prefix, DETAIL_ROWS_PER_COLLECTION);
    }

    private TenantContext contextFor(TenantRegistrationResult tenant) {
        return TenantContext.session(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, adminUserId(tenant.tenantId()));
        return session;
    }
}
