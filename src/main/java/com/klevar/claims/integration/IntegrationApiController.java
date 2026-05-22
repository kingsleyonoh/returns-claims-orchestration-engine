package com.klevar.claims.integration;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.klevar.claims.tenant.ApiTenantContextResolver;

@RestController
@RequestMapping("/api/integrations")
public class IntegrationApiController {

    private final ApiTenantContextResolver tenantContextResolver;
    private final IntegrationSettingsService settingsService;
    private final IntegrationConnectionTestService connectionTestService;
    private final DeliveryBackfillJob deliveryBackfillJob;

    public IntegrationApiController(ApiTenantContextResolver tenantContextResolver,
            IntegrationSettingsService settingsService, IntegrationConnectionTestService connectionTestService,
            DeliveryBackfillJob deliveryBackfillJob) {
        this.tenantContextResolver = tenantContextResolver;
        this.settingsService = settingsService;
        this.connectionTestService = connectionTestService;
        this.deliveryBackfillJob = deliveryBackfillJob;
    }

    @GetMapping
    public IntegrationsResponse list(HttpServletRequest request) {
        List<IntegrationResponse> integrations = settingsService.list(tenantContextResolver.currentTenant(request))
                .stream().map(IntegrationApiController::toResponse).toList();
        return new IntegrationsResponse(integrations);
    }

    @PatchMapping("/{name}")
    public IntegrationResponse patch(@PathVariable String name, @Valid @RequestBody PatchIntegrationRequest body,
            HttpServletRequest request) {
        return toResponse(settingsService.patch(tenantContextResolver.currentTenant(request), name,
                new IntegrationSettingsService.PatchCommand(body.enabled(), body.config())));
    }

    @PostMapping("/{name}/test")
    public ConnectionTestResponse test(@PathVariable String name, HttpServletRequest request) {
        IntegrationConnectionTestService.ConnectionTestResult result = connectionTestService.test(
                tenantContextResolver.currentTenant(request), name);
        return new ConnectionTestResponse(result.name(), result.status(), result.message());
    }

    @PostMapping("/delivery/backfill")
    public DeliveryBackfillResponse backfill(HttpServletRequest request) {
        int processed = deliveryBackfillJob.runOnce(tenantContextResolver.currentTenant(request));
        return new DeliveryBackfillResponse(processed, processed == 0 ? "skipped" : "processed");
    }

    private static IntegrationResponse toResponse(IntegrationSettingsService.IntegrationSetting setting) {
        return new IntegrationResponse(setting.name(), setting.enabled(), setting.runtimeEnabled(), setting.config(),
                setting.createdAt(), setting.updatedAt());
    }

    public record PatchIntegrationRequest(@NotNull Boolean enabled, JsonNode config) {
    }

    public record IntegrationsResponse(List<IntegrationResponse> integrations) {
    }

    public record IntegrationResponse(String name, boolean enabled, boolean runtimeEnabled, JsonNode config,
            Instant createdAt, Instant updatedAt) {
    }

    public record ConnectionTestResponse(String name, String status, String message) {
    }

    public record DeliveryBackfillResponse(int processed, String status) {
    }
}
