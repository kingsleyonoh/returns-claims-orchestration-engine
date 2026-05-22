package com.klevar.claims.claim;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
@RequestMapping("/api/claims")
public class ClaimApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final ClaimCreateService createService;
    private final ClaimQueryService queryService;
    private final ClaimTransitionService transitionService;
    private final ClaimMutationService mutationService;
    private final ClaimTimelineService timelineService;
    private final ObjectMapper objectMapper;

    public ClaimApiController(ApiTenantContextResolver tenantContextResolver, ClaimCreateService createService,
            ClaimQueryService queryService, ClaimTransitionService transitionService,
            ClaimMutationService mutationService, ClaimTimelineService timelineService, ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.createService = createService;
        this.queryService = queryService;
        this.transitionService = transitionService;
        this.mutationService = mutationService;
        this.timelineService = timelineService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public ClaimsResponse list(HttpServletRequest request) {
        List<ClaimResponse> claims = queryService.list(tenantContextResolver.currentTenant(request))
                .stream()
                .map(this::toResponse)
                .toList();
        return new ClaimsResponse(claims);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClaimResponse create(@Valid @RequestBody CreateClaimApiRequest body, HttpServletRequest request) {
        ClaimCase claim = createService.create(tenantContextResolver.currentTenant(request),
                new ClaimCreateService.CreateClaimCommand(body.shipmentId(), body.caseType(), body.priority(),
                        body.ownerUserId(), body.carrierDeadlineAt(), body.customerDeadlineAt(),
                        body.estimatedAmount(), body.refundAmount(), body.reimbursementAmount(), body.currency(),
                        body.summary(), json(body.classification())));
        return toResponse(claim);
    }

    @GetMapping("/{id}")
    public ClaimResponse get(@PathVariable UUID id, HttpServletRequest request) {
        return toResponse(queryService.get(tenantContextResolver.currentTenant(request), id));
    }

    @PatchMapping("/{id}")
    public ClaimResponse patch(@PathVariable UUID id, @Valid @RequestBody PatchClaimApiRequest body,
            HttpServletRequest request) {
        ClaimCase claim = mutationService.patch(tenantContextResolver.currentTenant(request), id,
                new ClaimMutationService.PatchClaimCommand(body.priority(), body.carrierDeadlineAt(),
                        body.customerDeadlineAt(), body.estimatedAmount(), body.refundAmount(),
                        body.reimbursementAmount(), body.currency(), body.summary(),
                        body.classification() == null ? null : json(body.classification())));
        return toResponse(claim);
    }

    @PostMapping("/{id}/assign")
    public ClaimResponse assign(@PathVariable UUID id, @Valid @RequestBody AssignClaimApiRequest body,
            HttpServletRequest request) {
        ClaimCase claim = mutationService.assign(tenantContextResolver.currentTenant(request), id,
                new ClaimMutationService.AssignClaimCommand(body.ownerUserId()));
        return toResponse(claim);
    }

    @PostMapping("/{id}/transition")
    public ClaimResponse transition(@PathVariable UUID id, @Valid @RequestBody TransitionClaimApiRequest body,
            HttpServletRequest request) {
        ClaimCase claim = transitionService.transition(tenantContextResolver.currentTenant(request), id,
                new ClaimTransitionService.TransitionCommand(body.status(), body.resolutionSummary()));
        return toResponse(claim);
    }

    @GetMapping("/{id}/timeline")
    public ClaimTimelineResponse timeline(@PathVariable UUID id, HttpServletRequest request) {
        return new ClaimTimelineResponse(timelineService.timeline(tenantContextResolver.currentTenant(request), id));
    }

    private ClaimResponse toResponse(ClaimCase claim) {
        return new ClaimResponse(claim.id(), claim.shipmentId(), claim.claimNumber(), claim.caseType(), claim.status(),
                claim.priority(), claim.ownerUserId(), claim.carrierDeadlineAt(), claim.customerDeadlineAt(),
                claim.estimatedAmount(), claim.refundAmount(), claim.reimbursementAmount(), claim.currency(),
                claim.summary(), readJson(claim.classification()), claim.resolutionSummary(), claim.createdAt(),
                claim.updatedAt());
    }

    private String json(JsonNode node) {
        return node == null || node.isNull() ? "{}" : node.toString();
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored claim JSON is invalid");
        }
    }

    public record ClaimsResponse(List<ClaimResponse> claims) {
    }

    public record CreateClaimApiRequest(
            UUID shipmentId,
            @NotBlank @Pattern(regexp = "(?i)failed_attempt|return_request|delivery_exception|incorrect_address|customer_refund|carrier_reimbursement|lost_parcel|damage_claim") String caseType,
            @Pattern(regexp = "(?i)low|medium|high|urgent") String priority,
            UUID ownerUserId,
            Instant carrierDeadlineAt,
            Instant customerDeadlineAt,
            @DecimalMin("0.00") BigDecimal estimatedAmount,
            @DecimalMin("0.00") BigDecimal refundAmount,
            @DecimalMin("0.00") BigDecimal reimbursementAmount,
            @Pattern(regexp = "(?i)[A-Z]{3}") String currency,
            @NotBlank @Size(max = 2000) String summary,
            JsonNode classification) {
    }

    public record PatchClaimApiRequest(
            @Pattern(regexp = "(?i)low|medium|high|urgent") String priority,
            Instant carrierDeadlineAt,
            Instant customerDeadlineAt,
            @DecimalMin("0.00") BigDecimal estimatedAmount,
            @DecimalMin("0.00") BigDecimal refundAmount,
            @DecimalMin("0.00") BigDecimal reimbursementAmount,
            @Pattern(regexp = "(?i)[A-Z]{3}") String currency,
            @Size(max = 2000) String summary,
            JsonNode classification) {
    }

    public record AssignClaimApiRequest(@NotNull UUID ownerUserId) {
    }

    public record TransitionClaimApiRequest(
            @NotBlank @Pattern(regexp = "(?i)intake|waiting_evidence|in_review|submitted|approved|rejected|resolved|closed") String status,
            @Size(max = 2000) String resolutionSummary) {
    }

    public record ClaimTimelineResponse(List<ClaimTimelineService.TimelineEvent> events) {
    }

    public record ClaimResponse(UUID id, UUID shipmentId, String claimNumber, String caseType, String status,
            String priority, UUID ownerUserId, Instant carrierDeadlineAt, Instant customerDeadlineAt,
            BigDecimal estimatedAmount, BigDecimal refundAmount, BigDecimal reimbursementAmount, String currency,
            String summary, JsonNode classification, String resolutionSummary, Instant createdAt, Instant updatedAt) {
    }
}
