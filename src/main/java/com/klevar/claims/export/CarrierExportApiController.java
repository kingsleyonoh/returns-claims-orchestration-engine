package com.klevar.claims.export;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
public class CarrierExportApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final CarrierExportService service;
    private final ObjectMapper objectMapper;

    public CarrierExportApiController(ApiTenantContextResolver tenantContextResolver, CarrierExportService service,
            ObjectMapper objectMapper) {
        this.tenantContextResolver = tenantContextResolver;
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/api/claims/{id}/exports")
    @ResponseStatus(HttpStatus.CREATED)
    public CarrierExportResponse generate(@PathVariable UUID id, @Valid @RequestBody GenerateExportRequest body,
            HttpServletRequest request) {
        return toResponse(service.generate(tenantContextResolver.currentTenant(request), id, body.format()));
    }

    @GetMapping("/api/claims/{id}/exports")
    public ClaimExportsResponse list(@PathVariable UUID id, HttpServletRequest request) {
        List<CarrierExportResponse> exports = service.listForClaim(tenantContextResolver.currentTenant(request), id)
                .stream().map(this::toResponse).toList();
        return new ClaimExportsResponse(id, exports);
    }

    @GetMapping("/api/exports/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, HttpServletRequest request) throws IOException {
        CarrierExportService.ExportDownload download = service.download(tenantContextResolver.currentTenant(request), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.fileName()).build().toString())
                .body(download.content());
    }

    @PatchMapping("/api/exports/{id}/status")
    public CarrierExportResponse updateStatus(@PathVariable UUID id, @Valid @RequestBody UpdateExportStatusRequest body,
            HttpServletRequest request) {
        return toResponse(service.updateStatus(tenantContextResolver.currentTenant(request), id,
                new CarrierExportService.UpdateStatusCommand(body.status(), body.failureReason())));
    }

    private CarrierExportResponse toResponse(CarrierExport export) {
        return new CarrierExportResponse(export.id(), export.caseId(), export.carrier(), export.format(),
                export.status(), readJson(export.payloadSnapshot()), export.submittedAt(), export.failureReason(),
                export.createdAt(), export.updatedAt());
    }

    private JsonNode readJson(String value) {
        try {
            return objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored carrier export JSON is invalid");
        }
    }

    public record GenerateExportRequest(@Pattern(regexp = "(?i)csv|json") String format) {
    }

    public record UpdateExportStatusRequest(
            @NotBlank @Pattern(regexp = "(?i)submitted|failed|canceled") String status,
            @Size(max = 500) String failureReason) {
    }

    public record ClaimExportsResponse(UUID claimId, List<CarrierExportResponse> exports) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CarrierExportResponse(UUID id, UUID caseId, String carrier, String format, String status,
            JsonNode payloadSnapshot, Instant submittedAt, String failureReason, Instant createdAt, Instant updatedAt) {
    }
}
