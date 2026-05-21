package com.klevar.claims.ui;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimDetailQueryService;
import com.klevar.claims.claim.ClaimTimelineService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.evidence.CreateEvidenceCommand;
import com.klevar.claims.evidence.EvidenceList;
import com.klevar.claims.evidence.EvidenceService;
import com.klevar.claims.export.CarrierExportService;
import com.klevar.claims.resolution.ResolutionActionService;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Controller
@RequestMapping("/claims/{id}")
public class ClaimDetailUiController {

    private static final int DETAIL_PANEL_FIRST_PAINT_LIMIT = 75;
    private static final List<String> ACTION_TYPES = List.of("refund", "reship", "reissue_label",
            "file_carrier_claim", "escalate_dispute", "close_no_action");
    private static final List<String> EXPORT_FORMATS = List.of("csv", "json");

    private final SessionTenantContextResolver resolver;
    private final ClaimDetailQueryService detailQueryService;
    private final EvidenceService evidenceService;
    private final ResolutionActionService actionService;
    private final CarrierExportService exportService;
    private final ObjectMapper objectMapper;

    public ClaimDetailUiController(SessionTenantContextResolver resolver, ClaimDetailQueryService detailQueryService,
            EvidenceService evidenceService, ResolutionActionService actionService,
            CarrierExportService exportService, ObjectMapper objectMapper) {
        this.resolver = resolver;
        this.detailQueryService = detailQueryService;
        this.evidenceService = evidenceService;
        this.actionService = actionService;
        this.exportService = exportService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public String claimDetail(@PathVariable UUID id, HttpServletRequest request, Model model) {
        addDetailModel(resolver.resolve(request), id, model, null);
        return "claims/detail";
    }

    @PostMapping("/evidence")
    public String attachEvidence(@PathVariable UUID id, @ModelAttribute EvidenceForm form,
            HttpServletRequest request, Model model, RedirectAttributes redirectAttributes) {
        TenantContext tenantContext = resolver.resolve(request);
        try {
            evidenceService.create(tenantContext, id, toCommand(form));
            redirectAttributes.addFlashAttribute("notice", "Evidence attached");
            return "redirect:/claims/" + id;
        } catch (RuntimeException | IOException ex) {
            addDetailModel(tenantContext, id, model, "Evidence could not be attached: " + ex.getMessage());
            return "claims/detail";
        }
    }

    @PostMapping("/actions")
    public String queueAction(@PathVariable UUID id, @ModelAttribute ActionForm form,
            HttpServletRequest request, Model model, RedirectAttributes redirectAttributes) {
        TenantContext tenantContext = resolver.resolve(request);
        try {
            actionService.queue(tenantContext, id, new ResolutionActionService.QueueCommand(form.actionType(),
                    form.idempotencyKey(), readJson(form.payload()), parseInstant(form.runAfter())));
            redirectAttributes.addFlashAttribute("notice", "Action queued");
            return "redirect:/claims/" + id;
        } catch (RuntimeException ex) {
            addDetailModel(tenantContext, id, model, "Action could not be queued: " + ex.getMessage());
            return "claims/detail";
        }
    }

    @PostMapping("/exports")
    public String generateExport(@PathVariable UUID id, @ModelAttribute ExportForm form,
            HttpServletRequest request, Model model, RedirectAttributes redirectAttributes) {
        TenantContext tenantContext = resolver.resolve(request);
        try {
            exportService.generate(tenantContext, id, form.format());
            redirectAttributes.addFlashAttribute("notice", "Carrier export generated");
            return "redirect:/claims/" + id;
        } catch (RuntimeException ex) {
            addDetailModel(tenantContext, id, model, "Export could not be generated: " + ex.getMessage());
            return "claims/detail";
        }
    }

    private void addDetailModel(TenantContext tenantContext, UUID id, Model model, String error) {
        ClaimDetailQueryService.ClaimDetail detail = detailQueryService.detail(tenantContext, id);
        ClaimCase claim = detail.claim();
        List<ClaimTimelineService.TimelineEvent> timeline = detail.timelineEvents();
        model.addAttribute("claim", claim);
        model.addAttribute("classificationFields", classificationFields(claim.classification()));
        model.addAttribute("timelineEvents", firstPaintRows(timeline));
        model.addAttribute("timelineTotalCount", detail.timelineTotalCount());
        model.addAttribute("auditEvents", firstPaintRows(detail.auditEvents()));
        model.addAttribute("auditTotalCount", detail.auditTotalCount());
        model.addAttribute("evidence", firstPaintEvidence(detail.evidence()));
        model.addAttribute("evidenceTotalCount", detail.evidenceTotalCount());
        model.addAttribute("actions", firstPaintRows(detail.actions()));
        model.addAttribute("actionsTotalCount", detail.actionsTotalCount());
        model.addAttribute("exports", firstPaintRows(detail.exports()));
        model.addAttribute("exportsTotalCount", detail.exportsTotalCount());
        model.addAttribute("actionTypes", ACTION_TYPES);
        model.addAttribute("exportFormats", EXPORT_FORMATS);
        model.addAttribute("error", error);
    }

    private EvidenceList firstPaintEvidence(EvidenceList evidence) {
        return new EvidenceList(evidence.claimId(), firstPaintRows(evidence.items()), evidence.checklist(),
                evidence.completeness());
    }

    private static <T> List<T> firstPaintRows(List<T> rows) {
        return rows.size() <= DETAIL_PANEL_FIRST_PAINT_LIMIT
                ? rows
                : rows.subList(0, DETAIL_PANEL_FIRST_PAINT_LIMIT);
    }

    private CreateEvidenceCommand toCommand(EvidenceForm form) throws IOException {
        MultipartFile file = form.file();
        boolean hasFile = file != null && !file.isEmpty();
        return new CreateEvidenceCommand(form.evidenceType(), form.title(), parseInstant(form.capturedAt()),
                form.payload(), hasFile ? file.getOriginalFilename() : null,
                hasFile ? file.getContentType() : null,
                hasFile ? Base64.getEncoder().encodeToString(file.getBytes()) : null);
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

    private JsonNode readJson(String payload) {
        try {
            return objectMapper.readTree(payload == null || payload.isBlank() ? "{}" : payload);
        } catch (Exception ex) {
            throw new IllegalArgumentException("payload must be valid JSON");
        }
    }

    private static Instant parseInstant(String value) {
        return value == null || value.isBlank() ? null : Instant.parse(value.strip());
    }

    public record ClassificationField(String name, String value) {
    }

    public record EvidenceForm(String evidenceType, String title, String capturedAt, String payload,
            MultipartFile file) {
    }

    public record ActionForm(String actionType, String idempotencyKey, String payload, String runAfter) {
    }

    public record ExportForm(String format) {
    }
}
