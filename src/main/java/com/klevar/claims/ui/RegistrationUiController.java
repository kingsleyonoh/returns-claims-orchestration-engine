package com.klevar.claims.ui;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.TenantRegistrationRequest;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantRegistrationService;

@Controller
public class RegistrationUiController {

    private final TenantRegistrationService registrationService;

    public RegistrationUiController(TenantRegistrationService registrationService) {
        if (registrationService == null) {
            throw new IllegalArgumentException("registrationService is required");
        }
        this.registrationService = registrationService;
    }

    @PostMapping("/register")
    public String submit(
            @Valid @ModelAttribute("form") RegistrationForm form,
            BindingResult bindingResult,
            HttpSession session,
            Model model) {
        if (bindingResult.hasErrors()) {
            model.addAttribute("error", "Registration could not be completed");
            model.addAttribute("validationErrors", bindingResult.getAllErrors()
                    .stream()
                    .map(error -> error.getDefaultMessage())
                    .toList());
            return "register";
        }
        try {
            TenantRegistrationResult result = registrationService.register(form.toRequest());
            session.setAttribute(SessionTenantContextResolver.TENANT_ID_SESSION_ATTRIBUTE, result.tenantId());
            session.setAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE, result.adminUserId());
            model.addAttribute("result", result);
            return "register-success";
        } catch (RuntimeException ex) {
            model.addAttribute("error", "Registration could not be completed: " + ex.getMessage());
            return "register";
        }
    }

    public static class RegistrationForm {
        @NotBlank(message = "Tenant slug is required")
        @Size(max = 80)
        @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "Tenant slug may contain letters, numbers, and hyphens")
        private String slug;

        @NotBlank(message = "Tenant display name is required")
        @Size(max = 200)
        private String displayName;

        @Size(max = 240)
        private String legalName;

        @NotBlank(message = "Admin email is required")
        @Email(message = "Admin email must be valid")
        @Size(max = 240)
        private String adminEmail;

        @NotBlank(message = "Admin display name is required")
        @Size(max = 200)
        private String adminDisplayName;

        @Size(max = 80)
        private String timezone;

        @Size(min = 3, max = 3)
        private String defaultCurrency;

        TenantRegistrationRequest toRequest() {
            return new TenantRegistrationRequest(slug, displayName, legalName, adminEmail,
                    adminDisplayName, null, timezone, defaultCurrency, "ui");
        }

        public String getSlug() { return slug; }
        public void setSlug(String slug) { this.slug = slug; }
        public String getDisplayName() { return displayName; }
        public void setDisplayName(String displayName) { this.displayName = displayName; }
        public String getLegalName() { return legalName; }
        public void setLegalName(String legalName) { this.legalName = legalName; }
        public String getAdminEmail() { return adminEmail; }
        public void setAdminEmail(String adminEmail) { this.adminEmail = adminEmail; }
        public String getAdminDisplayName() { return adminDisplayName; }
        public void setAdminDisplayName(String adminDisplayName) { this.adminDisplayName = adminDisplayName; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
        public String getDefaultCurrency() { return defaultCurrency; }
        public void setDefaultCurrency(String defaultCurrency) { this.defaultCurrency = defaultCurrency; }
    }
}
