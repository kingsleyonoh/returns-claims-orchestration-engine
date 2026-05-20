package com.klevar.claims.ui;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.claim.ClaimTimelineService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentManualCreateService;
import com.klevar.claims.shipment.ShipmentQueryService;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantUserService;

@Controller
@RequestMapping("/claims")
public class ClaimsUiController {

    private static final List<String> CARRIERS = List.of("dhl", "dpd", "gls", "manual");
    private static final List<String> CASE_TYPES = List.of("failed_attempt", "return_request", "delivery_exception",
            "incorrect_address", "customer_refund", "carrier_reimbursement", "lost_parcel", "damage_claim");
    private static final List<String> PRIORITIES = List.of("low", "medium", "high", "urgent");
    private static final List<String> STATUSES = List.of("intake", "waiting_evidence", "in_review", "submitted",
            "approved", "rejected", "resolved", "closed");
    private static final List<String> DEADLINES = List.of("overdue", "due_24h", "due_7d", "carrier", "customer",
            "no_deadline");

    private final SessionTenantContextResolver resolver;
    private final ShipmentQueryService shipmentQueryService;
    private final ShipmentManualCreateService shipmentCreateService;
    private final ClaimCreateService claimCreateService;
    private final ClaimQueryService claimQueryService;
    private final ClaimTimelineService timelineService;
    private final TenantUserService tenantUserService;
    private final ObjectMapper objectMapper;

    public ClaimsUiController(SessionTenantContextResolver resolver, ShipmentQueryService shipmentQueryService,
            ShipmentManualCreateService shipmentCreateService, ClaimCreateService claimCreateService,
            ClaimQueryService claimQueryService, ClaimTimelineService timelineService,
            TenantUserService tenantUserService, ObjectMapper objectMapper) {
        this.resolver = resolver;
        this.shipmentQueryService = shipmentQueryService;
        this.shipmentCreateService = shipmentCreateService;
        this.claimCreateService = claimCreateService;
        this.claimQueryService = claimQueryService;
        this.timelineService = timelineService;
        this.tenantUserService = tenantUserService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public String claimsQueue(@RequestParam(required = false) String status,
            @RequestParam(required = false) String ownerUserId,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String carrier,
            @RequestParam(required = false) String deadline,
            @RequestParam(required = false) String caseType,
            HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        ClaimQueueForm filter = new ClaimQueueForm(status, ownerUserId, priority, carrier, deadline, caseType);
        try {
            model.addAttribute("claims", claimQueryService.queue(tenantContext, filter.toServiceFilter()));
        } catch (IllegalArgumentException ex) {
            model.addAttribute("claims", List.of());
            model.addAttribute("error", ex.getMessage());
        }
        addQueueModel(tenantContext, model, filter);
        return "claims/index";
    }

    @GetMapping("/new")
    public String newClaim(HttpServletRequest request, Model model) {
        addIntakeModel(request, model, new ClaimIntakeForm("manual", null, null, "delivery_exception", null,
                "medium", null, null), null);
        return "claims/new";
    }

    @PostMapping("/new")
    public String createClaim(@ModelAttribute ClaimIntakeForm form, HttpServletRequest request,
            RedirectAttributes redirectAttributes, Model model) {
        try {
            TenantContext tenantContext = resolver.resolve(request);
            UUID shipmentId = resolveShipment(tenantContext, form).id();
            ClaimCase claim = claimCreateService.create(tenantContext, new ClaimCreateService.CreateClaimCommand(
                    shipmentId, form.caseType(), form.priority(), form.ownerUuid(), null, null, form.estimatedAmount(),
                    null, null, null, form.summary(), "{}"));
            redirectAttributes.addFlashAttribute("notice", "Claim " + claim.claimNumber() + " created");
            return "redirect:/claims/" + claim.id();
        } catch (RuntimeException ex) {
            addIntakeModel(request, model, form, "Claim could not be created: " + ex.getMessage());
            return "claims/new";
        }
    }

    @GetMapping("/{id}")
    public String claimDetail(@PathVariable UUID id, HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        ClaimCase claim = claimQueryService.get(tenantContext, id);
        model.addAttribute("claim", claim);
        model.addAttribute("classificationFields", classificationFields(claim.classification()));
        model.addAttribute("timelineEvents", timelineService.timeline(tenantContext, id));
        return "claims/detail";
    }

    private ShipmentQueryService.ShipmentSummary resolveShipment(TenantContext tenantContext, ClaimIntakeForm form) {
        String carrier = normalize(form.carrier(), "carrier");
        String trackingNumber = requireText(form.trackingNumber(), "trackingNumber");
        return shipmentQueryService.findByCarrierAndTracking(tenantContext, carrier, trackingNumber)
                .orElseGet(() -> toSummary(shipmentCreateService.create(tenantContext,
                        new ShipmentManualCreateService.CreateShipmentCommand(carrier, trackingNumber, null,
                                stripNullable(form.orderReference()), "registered", "{}", "{}", "{}"))));
    }

    private ShipmentQueryService.ShipmentSummary toSummary(ShipmentManualCreateService.Shipment shipment) {
        return new ShipmentQueryService.ShipmentSummary(shipment.id(), shipment.externalShipmentId(),
                shipment.trackingNumber(), shipment.carrier(), shipment.orderReference(), shipment.currentStatus(),
                shipment.recipientSnapshot(), shipment.deliveryAddressSnapshot(), shipment.metadata(),
                shipment.lastEventAt(), shipment.createdAt(), shipment.updatedAt());
    }

    private void addQueueModel(TenantContext tenantContext, Model model, ClaimQueueForm filter) {
        model.addAttribute("filter", filter);
        model.addAttribute("carriers", CARRIERS);
        model.addAttribute("caseTypes", CASE_TYPES);
        model.addAttribute("priorities", PRIORITIES);
        model.addAttribute("statuses", STATUSES);
        model.addAttribute("deadlines", DEADLINES);
        model.addAttribute("users", tenantUserService.list(tenantContext).stream()
                .filter(TenantUserService.TenantUser::active)
                .toList());
    }

    private List<ClassificationField> classificationFields(String classification) {
        try {
            JsonNode node = objectMapper.readTree(classification == null || classification.isBlank()
                    ? "{}" : classification);
            if (!node.isObject()) {
                return List.of();
            }
            List<ClassificationField> fields = new ArrayList<>();
            Iterator<String> names = node.fieldNames();
            while (names.hasNext()) {
                String name = names.next();
                fields.add(new ClassificationField(name, node.get(name).asText()));
            }
            return fields;
        } catch (Exception ex) {
            return List.of();
        }
    }

    private void addIntakeModel(HttpServletRequest request, Model model, ClaimIntakeForm form, String error) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("claimForm", form);
        model.addAttribute("carriers", CARRIERS);
        model.addAttribute("caseTypes", CASE_TYPES);
        model.addAttribute("priorities", PRIORITIES);
        model.addAttribute("users", tenantUserService.list(tenantContext).stream()
                .filter(TenantUserService.TenantUser::active)
                .toList());
        model.addAttribute("error", error);
    }

    private static String normalize(String value, String field) {
        String normalized = requireText(value, field).toLowerCase(Locale.ROOT);
        if (!CARRIERS.contains(normalized)) {
            throw new IllegalArgumentException(field + " is not supported");
        }
        return normalized;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static String stripNullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record ClassificationField(String name, String value) {
    }

    public record ClaimIntakeForm(String carrier, String trackingNumber, String orderReference, String caseType,
            String summary, String priority, String ownerUserId, BigDecimal estimatedAmount) {

        UUID ownerUuid() {
            return ownerUserId == null || ownerUserId.isBlank() ? null : UUID.fromString(ownerUserId);
        }
    }

    public record ClaimQueueForm(String status, String ownerUserId, String priority, String carrier, String deadline,
            String caseType) {
        ClaimQueryService.ClaimQueueFilter toServiceFilter() {
            return new ClaimQueryService.ClaimQueueFilter(emptyToNull(status), ownerUuid(), emptyToNull(priority),
                    emptyToNull(carrier), emptyToNull(deadline), emptyToNull(caseType), null);
        }

        private UUID ownerUuid() {
            return ownerUserId == null || ownerUserId.isBlank() ? null : UUID.fromString(ownerUserId);
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
