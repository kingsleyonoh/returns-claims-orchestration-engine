package com.klevar.claims.integration;

import org.springframework.stereotype.Service;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class IntegrationConnectionTestService {

    private final ClaimsRuntimeProperties.Integrations integrations;
    private final IntegrationTenantService tenantService;

    public IntegrationConnectionTestService(ClaimsRuntimeProperties runtimeProperties,
            IntegrationTenantService tenantService) {
        this.integrations = runtimeProperties.integrations();
        this.tenantService = tenantService;
    }

    public ConnectionTestResult test(TenantContext tenantContext, String integrationName) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
        IntegrationName name = IntegrationName.from(integrationName);
        if (!name.runtimeEnabled(integrations)) {
            return new ConnectionTestResult(name.value(), "disabled", "Runtime integration is disabled");
        }
        if (tenantService.enabledTenant(tenantContext.tenantId(), name.value()).isEmpty()) {
            return new ConnectionTestResult(name.value(), "disabled", "Tenant integration is disabled");
        }
        return new ConnectionTestResult(name.value(), "configured", "Integration is enabled for this tenant");
    }

    public record ConnectionTestResult(String name, String status, String message) {
    }
}
