package com.klevar.claims.ui;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.IntegrationConnectionTestService;
import com.klevar.claims.integration.IntegrationSettingsService;
import com.klevar.claims.integration.PolicyThresholdSettingsService;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.SessionUserAuthorizationService;

@Controller
@RequestMapping("/settings/integrations")
public class IntegrationSettingsUiController {

    private static final Map<String, String> TITLES = Map.of(
            "delivery-gateway", "Delivery Gateway",
            "notification-hub", "Notification Hub",
            "workflow-engine", "Workflow Engine",
            "dispute-workbench", "Dispute Workbench");

    private static final Map<String, String> DESCRIPTIONS = Map.of(
            "delivery-gateway", "Consume Redis tracking events and backfill shipment timelines.",
            "notification-hub", "Send claim lifecycle events to Notification Hub.",
            "workflow-engine", "Trigger escalation and resolution playbooks.",
            "dispute-workbench", "Open rejected or disputed claim exceptions.");

    private final SessionTenantContextResolver resolver;
    private final IntegrationSettingsService settingsService;
    private final IntegrationConnectionTestService connectionTestService;
    private final PolicyThresholdSettingsService thresholdSettingsService;
    private final SessionUserAuthorizationService authorizationService;
    private final ObjectMapper objectMapper;

    public IntegrationSettingsUiController(SessionTenantContextResolver resolver,
            IntegrationSettingsService settingsService,
            IntegrationConnectionTestService connectionTestService,
            PolicyThresholdSettingsService thresholdSettingsService,
            SessionUserAuthorizationService authorizationService,
            ObjectMapper objectMapper) {
        this.resolver = resolver;
        this.settingsService = settingsService;
        this.connectionTestService = connectionTestService;
        this.thresholdSettingsService = thresholdSettingsService;
        this.authorizationService = authorizationService;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public String integrations(HttpServletRequest request, Model model) {
        authorizationService.requireAdmin(request);
        addIntegrationsModel(request, model, null, null);
        return "settings/integrations";
    }

    @PostMapping("/{name}")
    public String updateIntegration(@PathVariable String name, @ModelAttribute IntegrationForm form,
            HttpServletRequest request, RedirectAttributes redirectAttributes, Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            settingsService.patch(tenantContext, name, new IntegrationSettingsService.PatchCommand(
                    Boolean.TRUE.equals(form.enabled()), parseJson(form.config())));
            redirectAttributes.addFlashAttribute("notice", title(name) + " settings saved");
            return "redirect:/settings/integrations";
        } catch (RuntimeException ex) {
            addIntegrationsModel(request, model, null, "Integration settings could not be saved: " + ex.getMessage());
            return "settings/integrations";
        }
    }

    @PostMapping("/{name}/test")
    public String testIntegration(@PathVariable String name, HttpServletRequest request, Model model) {
        authorizationService.requireAdmin(request);
        var result = connectionTestService.test(resolver.resolve(request), name);
        String notice = title(result.name()) + " connection test: " + result.message();
        addIntegrationsModel(request, model, notice, null);
        return "settings/integrations";
    }

    @PostMapping("/policy-thresholds")
    public String updateThresholds(@ModelAttribute PolicyThresholdForm form, HttpServletRequest request,
            RedirectAttributes redirectAttributes, Model model) {
        authorizationService.requireAdmin(request);
        try {
            thresholdSettingsService.save(resolver.resolve(request), form.toCommand());
            redirectAttributes.addFlashAttribute("notice", "Policy thresholds saved");
            return "redirect:/settings/integrations";
        } catch (RuntimeException ex) {
            addIntegrationsModel(request, model, null, "Policy thresholds could not be saved: " + ex.getMessage());
            return "settings/integrations";
        }
    }

    private void addIntegrationsModel(HttpServletRequest request, Model model, String notice, String error) {
        TenantContext tenantContext = resolver.resolve(request);
        List<IntegrationView> integrations = settingsService.list(tenantContext).stream()
                .map(this::toView)
                .toList();
        model.addAttribute("integrations", integrations);
        model.addAttribute("thresholds", thresholdSettingsService.get(tenantContext));
        model.addAttribute("notice", notice);
        model.addAttribute("error", error);
    }

    private IntegrationView toView(IntegrationSettingsService.IntegrationSetting setting) {
        return new IntegrationView(setting.name(), title(setting.name()), description(setting.name()), setting.enabled(),
                setting.runtimeEnabled(), configJson(setting.config()));
    }

    private JsonNode parseJson(String config) {
        try {
            return objectMapper.readTree(config == null || config.isBlank() ? "{}" : config);
        } catch (Exception ex) {
            throw new IllegalArgumentException("config must be valid JSON");
        }
    }

    private String configJson(JsonNode node) {
        try {
            JsonNode printable = node == null ? objectMapper.createObjectNode() : node;
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(printable);
        } catch (Exception ex) {
            throw new IllegalArgumentException("integration config must be JSON serializable", ex);
        }
    }

    private static String title(String name) {
        return TITLES.getOrDefault(name, name);
    }

    private static String description(String name) {
        return DESCRIPTIONS.getOrDefault(name, "Optional integration setting.");
    }

    public record IntegrationForm(Boolean enabled, String config) {
    }

    public record PolicyThresholdForm(Integer autoCaseCreationWindowHours, Integer failedAttemptEscalationThreshold,
            Integer carrierDeadlineWarningHours, Integer staleCaseEscalationHours) {
        PolicyThresholdSettingsService.SaveThresholdSettingsCommand toCommand() {
            return new PolicyThresholdSettingsService.SaveThresholdSettingsCommand(autoCaseCreationWindowHours,
                    failedAttemptEscalationThreshold, carrierDeadlineWarningHours, staleCaseEscalationHours);
        }
    }

    public record IntegrationView(String name, String title, String description, boolean enabled, boolean runtimeEnabled,
            String configJson) {
    }
}
