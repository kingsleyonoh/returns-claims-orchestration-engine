package com.klevar.claims.evidence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
public class EvidenceApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final EvidenceService evidenceService;
    private final ObjectMapper objectMapper;

    public EvidenceApiController(ApiTenantContextResolver tenantContextResolver, EvidenceService evidenceService,
            ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.evidenceService = evidenceService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/api/claims/{id}/evidence")
    public ClaimEvidenceResponse list(@PathVariable UUID id, HttpServletRequest request) {
        EvidenceList evidence = evidenceService.listForClaim(tenantContextResolver.currentTenant(request), id);
        return new ClaimEvidenceResponse(evidence.claimId(), evidence.items().stream().map(this::toResponse).toList(),
                evidence.checklist(), evidence.completeness());
    }

    @PostMapping("/api/claims/{id}/evidence")
    @ResponseStatus(HttpStatus.CREATED)
    public EvidenceItemResponse create(@PathVariable UUID id, @Valid @RequestBody CreateEvidenceApiRequest body,
            HttpServletRequest request) {
        EvidenceItem item = evidenceService.create(tenantContextResolver.currentTenant(request), id,
                new CreateEvidenceCommand(body.evidenceType(), body.title(), body.capturedAt(),
                        json(body.payload()), body.fileName(), body.contentType(), body.contentBase64()));
        return toResponse(item);
    }

    @GetMapping("/api/evidence/{id}")
    public EvidenceItemResponse get(@PathVariable UUID id, HttpServletRequest request) {
        return toResponse(evidenceService.get(tenantContextResolver.currentTenant(request), id));
    }

    @DeleteMapping("/api/evidence/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id, HttpServletRequest request) {
        evidenceService.delete(tenantContextResolver.currentTenant(request), id);
    }

    private EvidenceItemResponse toResponse(EvidenceItem item) {
        JsonNode payload = readJson(item.payload());
        return new EvidenceItemResponse(item.id(), item.caseId(), item.evidenceType(), item.title(), item.storageRef(),
                item.contentHash(), item.capturedAt(), withoutInternalFile(payload), file(payload, item), item.createdAt(),
                item.updatedAt());
    }

    private String json(JsonNode node) {
        return node == null || node.isNull() ? "{}" : node.toString();
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored evidence JSON is invalid");
        }
    }

    private JsonNode withoutInternalFile(JsonNode payload) {
        if (!payload.isObject()) {
            return payload;
        }
        ObjectNode copy = payload.deepCopy();
        copy.remove("_file");
        return copy;
    }

    private EvidenceFileResponse file(JsonNode payload, EvidenceItem item) {
        JsonNode file = payload.get("_file");
        if (file == null || !file.isObject() || item.storageRef() == null || item.contentHash() == null) {
            return null;
        }
        return new EvidenceFileResponse(file.path("fileName").asText(), file.path("contentType").asText(),
                file.path("storageProvider").asText(), file.path("storageBucket").asText(),
                file.path("storageKey").asText(), file.path("byteSize").asLong());
    }

    public record CreateEvidenceApiRequest(
            @NotBlank @Size(max = 120) String evidenceType,
            @NotBlank @Size(max = 300) String title,
            Instant capturedAt,
            JsonNode payload,
            @Size(max = 255) String fileName,
            @Size(max = 120) String contentType,
            String contentBase64) {
    }

    public record ClaimEvidenceResponse(UUID claimId, List<EvidenceItemResponse> items,
            EvidenceChecklist checklist, EvidenceCompleteness completeness) {
    }

    public record EvidenceItemResponse(UUID id, UUID caseId, String evidenceType, String title, String storageRef,
            String contentHash, Instant capturedAt, JsonNode payload, EvidenceFileResponse file, Instant createdAt,
            Instant updatedAt) {
    }

    public record EvidenceFileResponse(String fileName, String contentType, String storageProvider, String storageBucket,
            String storageKey, long byteSize) {
    }
}
