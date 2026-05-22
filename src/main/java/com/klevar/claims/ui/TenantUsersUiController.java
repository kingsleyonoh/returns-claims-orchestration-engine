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

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.SessionTenantContextResolver;
import com.klevar.claims.tenant.SessionUserAuthorizationService;
import com.klevar.claims.tenant.TenantUserService;

@Controller
@RequestMapping("/settings/users")
public class TenantUsersUiController {

    private static final List<String> ROLES = List.of("admin", "manager", "agent", "viewer");

    private final SessionTenantContextResolver resolver;
    private final TenantUserService userService;
    private final SessionUserAuthorizationService authorizationService;

    public TenantUsersUiController(
            SessionTenantContextResolver resolver,
            TenantUserService userService,
            SessionUserAuthorizationService authorizationService) {
        this.resolver = resolver;
        this.userService = userService;
        this.authorizationService = authorizationService;
    }

    @GetMapping
    public String users(HttpServletRequest request, Model model) {
        addUsersModel(request, model, null);
        return "settings/users";
    }

    @PostMapping
    public String create(
            @ModelAttribute UserForm form,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes,
            Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            userService.create(tenantContext, new TenantUserService.CreateTenantUserCommand(
                    form.email(), form.displayName(), form.role(), null));
            redirectAttributes.addFlashAttribute("notice", "User created");
            return "redirect:/settings/users";
        } catch (RuntimeException ex) {
            addUsersModel(request, model, "User could not be created: " + ex.getMessage());
            return "settings/users";
        }
    }

    @PostMapping("/{id}")
    public String patch(
            @PathVariable UUID id,
            @ModelAttribute PatchUserForm form,
            HttpServletRequest request,
            RedirectAttributes redirectAttributes,
            Model model) {
        authorizationService.requireAdmin(request);
        try {
            TenantContext tenantContext = resolver.resolve(request);
            userService.patch(tenantContext, id, new TenantUserService.PatchTenantUserCommand(
                    form.displayName(), form.role(), form.active()));
            redirectAttributes.addFlashAttribute("notice", "User updated");
            return "redirect:/settings/users";
        } catch (RuntimeException ex) {
            addUsersModel(request, model, "User could not be updated: " + ex.getMessage());
            return "settings/users";
        }
    }

    private void addUsersModel(HttpServletRequest request, Model model, String error) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("users", userService.list(tenantContext));
        model.addAttribute("roles", ROLES);
        model.addAttribute("userForm", new UserForm(null, null, "agent"));
        model.addAttribute("error", error);
    }

    public record UserForm(String email, String displayName, String role) {
    }

    public record PatchUserForm(String displayName, String role, Boolean active) {
    }
}
