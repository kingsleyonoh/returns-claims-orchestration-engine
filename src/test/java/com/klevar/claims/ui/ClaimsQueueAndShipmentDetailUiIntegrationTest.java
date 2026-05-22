package com.klevar.claims.ui;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentEventIngestionService;
import com.klevar.claims.shipment.ShipmentManualCreateService;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantUserService;

class ClaimsQueueAndShipmentDetailUiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ShipmentManualCreateService shipmentCreateService;

    @Autowired
    private ShipmentEventIngestionService eventIngestionService;

    @Autowired
    private ClaimCreateService claimCreateService;

    @Autowired
    private TenantUserService tenantUserService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void claimsQueueFiltersDenseTenantScopedRowsAndOffersSavedKeyboardTriage() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claims-queue-a");
        TenantRegistrationResult tenantB = registerTenant("claims-queue-b");
        TenantContext contextA = context(tenantA);
        TenantContext contextB = context(tenantB);
        UUID adminA = adminUserId(tenantA.tenantId());
        UUID ownerA = tenantUserService.create(contextA, new TenantUserService.CreateTenantUserCommand(
                "queue-agent-a@example.test", "Queue Agent A", "agent", "encoded-placeholder")).id();
        UUID otherOwnerA = tenantUserService.create(contextA, new TenantUserService.CreateTenantUserCommand(
                "queue-agent-b@example.test", "Queue Agent B", "agent", "encoded-placeholder")).id();
        var matchingShipment = shipment(contextA, "dhl", "QUEUE-DHL-001");
        var otherShipment = shipment(contextA, "dpd", "QUEUE-DPD-001");
        ClaimCase matching = claim(contextA, matchingShipment.id(), "delivery_exception", "high", ownerA,
                Instant.now().plus(2, ChronoUnit.DAYS), "Filtered DHL exception");
        ClaimCase wrongCarrier = claim(contextA, otherShipment.id(), "delivery_exception", "high", ownerA,
                Instant.now().plus(2, ChronoUnit.DAYS), "Filtered-out DPD exception");
        ClaimCase wrongOwner = claim(contextA, matchingShipment.id(), "delivery_exception", "high", otherOwnerA,
                Instant.now().plus(2, ChronoUnit.DAYS), "Filtered-out owner exception");
        ClaimCase tenantBClaim = claim(contextB, shipment(contextB, "dhl", "QUEUE-DHL-B").id(),
                "delivery_exception", "high", adminUserId(tenantB.tenantId()),
                Instant.now().plus(2, ChronoUnit.DAYS), "Tenant B hidden exception");

        mockMvc.perform(get("/claims")
                        .session(sessionFor(tenantA, adminA))
                        .param("status", "intake")
                        .param("ownerUserId", ownerA.toString())
                        .param("priority", "high")
                        .param("carrier", "dhl")
                        .param("deadline", "due_7d")
                        .param("caseType", "delivery_exception"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Claims Queue")))
                .andExpect(content().string(containsString("Saved filters")))
                .andExpect(content().string(containsString("Keyboard: / filters")))
                .andExpect(content().string(containsString("data-claims-triage")))
                .andExpect(content().string(containsString("aria-keyshortcuts=\"ArrowDown ArrowUp Enter / s\"")))
                .andExpect(content().string(containsString(matching.claimNumber())))
                .andExpect(content().string(containsString("Filtered DHL exception")))
                .andExpect(content().string(not(containsString(wrongCarrier.summary()))))
                .andExpect(content().string(not(containsString(wrongOwner.summary()))))
                .andExpect(content().string(not(containsString(tenantBClaim.summary()))));
    }

    @Test
    void claimsQueueRejectsUnsupportedFiltersWithoutReturningRows() throws Exception {
        TenantRegistrationResult tenant = registerTenant("claims-queue-invalid");
        TenantContext context = context(tenant);
        ClaimCase claim = claim(context, shipment(context, "dhl", "QUEUE-INVALID-001").id(),
                "delivery_exception", "high", adminUserId(tenant.tenantId()),
                Instant.now().plus(1, ChronoUnit.DAYS), "Should not render for invalid filter");

        mockMvc.perform(get("/claims").session(sessionFor(tenant)).param("status", "not_a_status"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Unsupported filter value for status")))
                .andExpect(content().string(not(containsString(claim.claimNumber()))));
    }

    @Test
    void claimDetailShowsSummaryClassificationAndCombinedTimelineForSessionTenant() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claim-detail-a");
        TenantRegistrationResult tenantB = registerTenant("claim-detail-b");
        UUID claimId = createClaimDetailFixture(tenantA.apiKey(), "CLAIM-DETAIL-A",
                "Returned parcel is damaged", "Tenant A visible evidence");
        createClaimDetailFixture(tenantB.apiKey(), "CLAIM-DETAIL-B", "Tenant B hidden summary",
                "Tenant B hidden evidence");

        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenantA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Claim Summary")))
                .andExpect(content().string(containsString("Returned parcel is damaged")))
                .andExpect(content().string(containsString("Classification")))
                .andExpect(content().string(containsString("returned damaged")))
                .andExpect(content().string(containsString("Combined Timeline")))
                .andExpect(content().string(containsString("shipment_event")))
                .andExpect(content().string(containsString("evidence")))
                .andExpect(content().string(containsString("resolution_action")))
                .andExpect(content().string(containsString("carrier_export")))
                .andExpect(content().string(containsString("Tenant A visible evidence")))
                .andExpect(content().string(not(containsString("Tenant B hidden summary"))))
                .andExpect(content().string(not(containsString("Tenant B hidden evidence"))));
    }

    @Test
    void claimDetailRejectsCrossTenantClaimAccess() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("claim-detail-owner");
        TenantRegistrationResult tenantB = registerTenant("claim-detail-intruder");
        UUID claimId = createClaimDetailFixture(tenantA.apiKey(), "CLAIM-HIDDEN", "Hidden claim detail",
                "Hidden evidence detail");

        mockMvc.perform(get("/claims/" + claimId).session(sessionFor(tenantB)))
                .andExpect(status().isNotFound());
    }

    @Test
    void shipmentDetailShowsTenantScopedEventTimelineAndLinkedClaims() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("shipment-detail-a");
        TenantRegistrationResult tenantB = registerTenant("shipment-detail-b");
        TenantContext contextA = context(tenantA);
        TenantContext contextB = context(tenantB);
        var shipment = shipment(contextA, "gls", "SHIP-TIMELINE-001");
        appendEvent(contextA, "gls", "SHIP-TIMELINE-001", "in_transit", "event-a-1");
        appendEvent(contextA, "gls", "SHIP-TIMELINE-001", "exception", "event-a-2");
        ClaimCase linked = claim(contextA, shipment.id(), "delivery_exception", "urgent",
                adminUserId(tenantA.tenantId()), Instant.now().plus(3, ChronoUnit.DAYS),
                "Linked shipment claim");
        ClaimCase tenantBClaim = claim(contextB, shipment(contextB, "gls", "SHIP-TIMELINE-B").id(),
                "delivery_exception", "urgent", adminUserId(tenantB.tenantId()),
                Instant.now().plus(3, ChronoUnit.DAYS), "Tenant B linked claim hidden");

        mockMvc.perform(get("/shipments/" + shipment.id()).session(sessionFor(tenantA)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Shipment Detail")))
                .andExpect(content().string(containsString("SHIP-TIMELINE-001")))
                .andExpect(content().string(containsString("exception")))
                .andExpect(content().string(containsString("in_transit")))
                .andExpect(content().string(containsString(linked.claimNumber())))
                .andExpect(content().string(containsString("Linked shipment claim")))
                .andExpect(content().string(not(containsString(tenantBClaim.summary()))));
    }

    @Test
    void shipmentDetailRejectsCrossTenantShipmentAccess() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("shipment-detail-owner");
        TenantRegistrationResult tenantB = registerTenant("shipment-detail-intruder");
        var tenantAShipment = shipment(context(tenantA), "manual", "SHIP-HIDDEN-001");

        mockMvc.perform(get("/shipments/" + tenantAShipment.id()).session(sessionFor(tenantB)))
                .andExpect(status().isNotFound());
    }

    private ShipmentManualCreateService.Shipment shipment(TenantContext context, String carrier, String tracking) {
        return shipmentCreateService.create(context, new ShipmentManualCreateService.CreateShipmentCommand(
                carrier, tracking, null, "ORDER-" + tracking, "registered", "{}", "{}", "{}"));
    }

    private void appendEvent(TenantContext context, String carrier, String tracking, String status, String eventId) {
        eventIngestionService.upsertFromEvent(context, new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                carrier, tracking, null, "ORDER-" + tracking, eventId, status, Instant.now(), "{}", "{}", "{}", "{}"));
    }

    private ClaimCase claim(TenantContext context, UUID shipmentId, String caseType, String priority,
            UUID ownerId, Instant deadline, String summary) {
        return claimCreateService.create(context, new ClaimCreateService.CreateClaimCommand(shipmentId, caseType,
                priority, ownerId, deadline, null, BigDecimal.TEN, null, null, "GBP", summary, "{}"));
    }

    private UUID createClaimDetailFixture(String apiKey, String trackingNumber, String summary,
            String evidenceTitle) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"returned"}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        mockMvc.perform(post("/api/shipments/{id}/events", shipmentId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceEventId":"%s-event","status":"returned","occurredAt":"2026-05-19T10:15:30Z"}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated());
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"return_request","summary":"%s","priority":"high","classification":{"reason":"returned damaged","carrierCode":"DHL-RET"}}
                                """.formatted(shipmentId, summary)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID claimId = UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
        mockMvc.perform(post("/api/claims/{id}/evidence", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceType":"tracking_history","title":"%s"}
                                """.formatted(evidenceTitle)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/claims/{id}/actions", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"actionType":"file_carrier_claim","idempotencyKey":"%s-action"}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"json"}
                                """))
                .andExpect(status().isCreated());
        return claimId;
    }

    private TenantContext context(TenantRegistrationResult tenant) {
        return TenantContext.session(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant) {
        return sessionFor(tenant, adminUserId(tenant.tenantId()));
    }

    private MockHttpSession sessionFor(TenantRegistrationResult tenant, UUID userId) {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, tenant.tenantId());
        session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, userId);
        return session;
    }
}
