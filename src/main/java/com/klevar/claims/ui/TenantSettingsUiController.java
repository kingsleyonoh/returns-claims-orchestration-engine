package com.klevar.claims.ui;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.SessionUserAuthorizationService;
import com.klevar.claims.tenant.TenantApiKeyRotationService;
import com.klevar.claims.tenant.TenantProfileService;

@Controller
@RequestMapping("/settings")
public class TenantSettingsUiController {

    private final SessionTenantContextResolver resolver;
    private final TenantProfileService profileService;
    private final TenantApiKeyRotationService rotationService;
    private final SessionUserAuthorizationService authorizationService;

    public TenantSettingsUiController(
            SessionTenantContextResolver resolver,
            TenantProfileService profileService,
            TenantApiKeyRotationService rotationService,
            SessionUserAuthorizationService authorizationService) {
        this.resolver = resolver;
        this.profileService = profileService;
        this.rotationService = rotationService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    public String settings(HttpServletRequest request, Model model) {
        addSettingsModel(request, model, null);
        return "settings/index";
    }

    @GetMapping("/integrations")
    public String integrations(HttpServletRequest request, Model model) {
        resolver.resolve(request);
        model.addAttribute("integrations", IntegrationOption.defaults());
        return "settings/integrations";
    }

    @PostMapping("/profile")
    public String updateProfile(
            @ModelAttribute ProfileForm form,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes,
            Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            profileService.updateProfile(tenantContext, new TenantProfileService.UpdateTenantProfileCommand(
                    form.displayName(), form.legalName(), form.timezone(), form.defaultCurrency()));
            redirectAttributes.addFlashAttribute("notice", "Tenant profile updated");
            return "redirect:/settings";
        } catch (RuntimeException ex) {
            addSettingsModel(request, model, "Tenant profile could not be updated: " + ex.getMessage());
            return "settings/index";
        }
    }

    @PostMapping("/api-key/rotate")
    public String rotateApiKey(HttpServletRequest request, Model model) {
        authorizationService.requireAdmin(request);
        TenantContext tenantContext = resolver.resolve(request);
        var rotation = rotationService.rotate(tenantContext);
        addSettingsModel(request, model, null);
        model.addAttribute("newApiKey", rotation.apiKey());
        model.addAttribute("notice", "API key rotated. Copy it now; it will not be shown again.");
        return "settings/index";
    }

    private void addSettingsModel(HttpServletRequest request, Model model, String error) {
        TenantContext tenantContext = resolver.resolve(request);
        TenantProfileService.TenantProfile profile = profileService.profileFor(tenantContext);
        model.addAttribute("profile", profile);
        model.addAttribute("profileForm", ProfileForm.from(profile));
        model.addAttribute("error", error);
    }

    public record ProfileForm(String displayName, String legalName, String timezone, String defaultCurrency) {
        static ProfileForm from(TenantProfileService.TenantProfile profile) {
            return new ProfileForm(profile.displayName(), profile.legalName(), profile.timezone(), profile.defaultCurrency());
        }
    }

    public record IntegrationOption(String name, String description) {
        static List<IntegrationOption> defaults() {
            return List.of(
                    new IntegrationOption("Delivery Gateway", "Tracking ingestion is disabled by default."),
                    new IntegrationOption("Notification Hub", "Claim lifecycle notifications are disabled by default."),
                    new IntegrationOption("Workflow Engine", "Escalation playbooks are disabled by default."),
                    new IntegrationOption("Dispute Workbench", "Dispute exceptions are disabled by default."));
        }
    }
}
