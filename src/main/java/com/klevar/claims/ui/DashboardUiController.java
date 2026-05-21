package com.klevar.claims.ui;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.tenant.SessionTenantContextResolver;

@Controller
@RequestMapping("/app")
public class DashboardUiController {

    private final SessionTenantContextResolver resolver;
    private final DashboardQueryService dashboardQueryService;

    public DashboardUiController(SessionTenantContextResolver resolver, DashboardQueryService dashboardQueryService) {
        this.resolver = resolver;
        this.dashboardQueryService = dashboardQueryService;
    }

    @GetMapping({"", "/dashboard"})
    public String dashboard(HttpServletRequest request, Model model) {
        TenantContext tenantContext = resolver.resolve(request);
        model.addAttribute("metrics", dashboardQueryService.metrics(tenantContext));
        return "dashboard/index";
    }
}
