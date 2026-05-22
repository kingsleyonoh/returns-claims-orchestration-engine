package com.klevar.claims.ui;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.klevar.claims.carrier.CarrierAccountService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.SessionUserAuthorizationService;

@Controller
@RequestMapping("/settings/carriers")
public class CarrierAccountsUiController {

    private static final List<String> CARRIERS = List.of("dhl", "dpd", "gls", "manual");
    private static final List<String> FORMATS = List.of("csv", "json");

    private final SessionTenantContextResolver resolver;
    private final CarrierAccountService carrierAccountService;
    private final SessionUserAuthorizationService authorizationService;

    public CarrierAccountsUiController(
            SessionTenantContextResolver resolver,
            CarrierAccountService carrierAccountService,
            SessionUserAuthorizationService authorizationService) {
        this.resolver = resolver;
        this.carrierAccountService = carrierAccountService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    public String carriers(HttpServletRequest request, Model model) {
        addCarriersModel(request, model, null);
        return "settings/carriers";
    }

    @PostMapping
    public String create(
            @ModelAttribute CarrierForm form,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes,
            Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            carrierAccountService.create(tenantContext, form.toCreateCommand());
            redirectAttributes.addFlashAttribute("notice", "Carrier account created");
            return "redirect:/settings/carriers";
        } catch (RuntimeException ex) {
            addCarriersModel(request, model, "Carrier account could not be saved: " + ex.getMessage());
            return "settings/carriers";
        }
    }

    @PostMapping("/{id}")
    public String update(
            @PathVariable UUID id,
            @ModelAttribute CarrierForm form,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes,
            Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            carrierAccountService.update(tenantContext, id, form.toUpdateCommand());
            redirectAttributes.addFlashAttribute("notice", "Carrier account updated");
            return "redirect:/settings/carriers";
        } catch (RuntimeException ex) {
            addCarriersModel(request, model, "Carrier account could not be saved: " + ex.getMessage());
            return "settings/carriers";
        }
    }

    private void addCarriersModel(HttpServletRequest request, Model model, String error) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("accounts", carrierAccountService.list(tenantContext));
        model.addAttribute("carriers", CARRIERS);
        model.addAttribute("formats", FORMATS);
        model.addAttribute("carrierForm", new CarrierForm("manual", null, null, 14, "{}", "csv", true));
        model.addAttribute("error", error);
    }

    public record CarrierForm(
            String carrier,
            String displayName,
            String claimsPortalUrl,
            Integer claimDeadlineDays,
            String evidenceRequirements,
            String exportFormat,
            Boolean enabled) {

        CarrierAccountService.CreateCarrierAccountCommand toCreateCommand() {
            return new CarrierAccountService.CreateCarrierAccountCommand(carrier, displayName, claimsPortalUrl,
                    claimDeadlineDays, evidenceRequirements, exportFormat, enabled);
        }

        CarrierAccountService.UpdateCarrierAccountCommand toUpdateCommand() {
            return new CarrierAccountService.UpdateCarrierAccountCommand(displayName, claimsPortalUrl,
                    claimDeadlineDays, evidenceRequirements, exportFormat, enabled);
        }
    }
}
