package com.klevar.claims.ui;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.klevar.claims.common.audit.AuditLogQueryService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Controller
@RequestMapping("/settings/audit-log")
public class AuditLogUiController {

    private final SessionTenantContextResolver resolver;
    private final AuditLogQueryService auditLogQueryService;

    public AuditLogUiController(SessionTenantContextResolver resolver, AuditLogQueryService auditLogQueryService) {
        this.resolver = resolver;
        this.auditLogQueryService = auditLogQueryService;
    }

    @GetMapping
    public String auditLog(@RequestParam(required = false) String entityType,
            @RequestParam(required = false) String entityId,
            HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        AuditFilter filter = new AuditFilter(entityType, entityId);
        model.addAttribute("filter", filter);
        model.addAttribute("auditEntries", List.of());
        model.addAttribute("auditEntryCount", 0);
        if (!filter.hasInput()) {
            return "settings/audit-log";
        }
        try {
            List<AuditLogQueryService.AuditLogEntry> entries = auditLogQueryService.listForEntity(tenantContext,
                    entityType, UUID.fromString(entityId));
            model.addAttribute("auditEntries", entries);
            model.addAttribute("auditEntryCount", entries.size());
        } catch (IllegalArgumentException ex) {
            model.addAttribute("error", errorMessage(ex));
        }
        return "settings/audit-log";
    }

    private static String errorMessage(IllegalArgumentException ex) {
        if (ex.getMessage() != null && ex.getMessage().contains("Invalid UUID")) {
            return "Entity ID must be a valid UUID";
        }
        return ex.getMessage() == null ? "Audit filter is invalid" : ex.getMessage();
    }

    public record AuditFilter(String entityType, String entityId) {
        public boolean hasInput() {
            return (entityType != null && !entityType.isBlank()) || (entityId != null && !entityId.isBlank());
        }
    }
}
