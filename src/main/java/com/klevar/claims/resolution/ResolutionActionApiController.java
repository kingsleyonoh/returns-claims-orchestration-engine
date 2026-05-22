package com.klevar.claims.resolution;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
public class ResolutionActionApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final ResolutionActionService service;
    private final ObjectMapper objectMapper;

    public ResolutionActionApiController(ApiTenantContextResolver tenantContextResolver,
            ResolutionActionService service, ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/claims/{id}/actions")
    public ResponseEntity<ResolutionActionResponse> queue(@PathVariable UUID id,
            @Valid @RequestBody QueueActionRequest body, HttpServletRequest request) {
        ResolutionActionService.QueueResult result = service.queue(tenantContextResolver.currentTenant(request), id,
                new ResolutionActionService.QueueCommand(body.actionType(), body.idempotencyKey(), body.payload(),
                        body.runAfter()));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(toResponse(result.action()));
    }

    @GetMapping("/api/claims/{id}/actions")
    public ClaimActionsResponse list(@PathVariable UUID id, HttpServletRequest request) {
        List<ResolutionActionResponse> actions = service.listForClaim(tenantContextResolver.currentTenant(request), id)
                .stream()
                .map(this::toResponse)
                .toList();
        return new ClaimActionsResponse(id, actions);
    }

    private ResolutionActionResponse toResponse(ResolutionAction action) {
        return new ResolutionActionResponse(action.id(), action.caseId(), action.actionType(), action.status(),
                readJson(action.payload()), readJson(action.result()), action.runAfter(), action.createdAt(),
                action.updatedAt());
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored resolution action JSON is invalid");
        }
    }

    public record QueueActionRequest(
            @NotBlank @Pattern(regexp = "(?i)refund|reship|reissue_label|file_carrier_claim|escalate_dispute|close_no_action") String actionType,
            @NotBlank @Size(max = 200) String idempotencyKey,
            JsonNode payload,
            Instant runAfter) {
    }

    public record ClaimActionsResponse(UUID claimId, List<ResolutionActionResponse> actions) {
    }

    public record ResolutionActionResponse(UUID id, UUID caseId, String actionType, String status,
            JsonNode payload, JsonNode result, Instant runAfter, Instant createdAt, Instant updatedAt) {
    }
}
