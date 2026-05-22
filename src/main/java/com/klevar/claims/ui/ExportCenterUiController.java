package com.klevar.claims.ui;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.export.CarrierExport;
import com.klevar.claims.export.CarrierExportService;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Controller
@RequestMapping("/exports")
public class ExportCenterUiController {

    private static final List<String> STATUSES = List.of("submitted", "failed", "canceled");

    private final SessionTenantContextResolver resolver;
    private final CarrierExportService exportService;
    private final ObjectMapper objectMapper;

    public ExportCenterUiController(SessionTenantContextResolver resolver, CarrierExportService exportService,
            ObjectMapper objectMapper) {
        this.resolver = resolver;
        this.exportService = exportService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public String exportCenter(HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("exports", exportService.listForTenant(tenantContext).stream().map(this::toRow).toList());
        model.addAttribute("exportStatuses", STATUSES);
        return "exports/index";
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, HttpServletRequest request) throws java.io.IOException {
        CarrierExportService.ExportDownload download = exportService.download(resolver.resolve(request), id);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(download.fileName()).build().toString())
                .body(download.content());
    }

    @PostMapping("/{id}/status")
    public String updateStatus(@PathVariable UUID id, @ModelAttribute StatusForm form,
            HttpServletRequest request, RedirectAttributes redirectAttributes) {
        TenantContext tenantContext = resolver.resolve(request);
        exportService.updateStatus(tenantContext, id,
                new CarrierExportService.UpdateStatusCommand(form.status(), form.failureReason()));
        redirectAttributes.addFlashAttribute("notice", "Export status updated");
        return "redirect:/exports";
    }

    private ExportRow toRow(CarrierExport export) {
        JsonNode snapshot = readJson(export.payloadSnapshot());
        JsonNode claim = snapshot.path("claim");
        JsonNode shipment = snapshot.path("shipment");
        return new ExportRow(export.id(), export.caseId(), export.carrier(), export.format(), export.status(),
                claim.path("claimNumber").asText(""), claim.path("summary").asText(""),
                shipment.path("trackingNumber").asText(""), export.submittedAt(), export.failureReason());
    }

    private JsonNode readJson(String payload) {
        try {
            return objectMapper.readTree(payload == null || payload.isBlank() ? "{}" : payload);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored carrier export JSON is invalid");
        }
    }

    public record StatusForm(String status, String failureReason) {
    }

    public record ExportRow(UUID id, UUID caseId, String carrier, String format, String status,
            String claimNumber, String summary, String trackingNumber, java.time.Instant submittedAt,
            String failureReason) {
    }
}
