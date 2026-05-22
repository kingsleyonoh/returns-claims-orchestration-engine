package com.klevar.claims.integration;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.resolution.ResolutionAction;

@Service
public class DisputeWorkbenchService {

    private static final String INTEGRATION_NAME = "dispute-workbench";

    private final ClaimsRuntimeProperties.DisputeWorkbench properties;
    private final IntegrationTenantService tenantService;
    private final DisputeWorkbenchClient client;

    public DisputeWorkbenchService(ClaimsRuntimeProperties runtimeProperties, IntegrationTenantService tenantService,
            DisputeWorkbenchClient client) {
        this.properties = runtimeProperties.integrations().disputeWorkbench();
        this.tenantService = tenantService;
        this.client = client;
    }

    public void createRejectedClaimException(TenantContext tenantContext, ClaimCase claim) {
        requireTenant(tenantContext);
        if (claim == null) {
            throw new IllegalArgumentException("claim is required");
        }
        if (!enabledForTenant(tenantContext)) {
            return;
        }
        client.createException(basePayload(tenantContext, claim, "rejected_claim"));
    }

    public void createDisputedClaimException(TenantContext tenantContext, ClaimCase claim, ResolutionAction action) {
        requireTenant(tenantContext);
        if (claim == null || action == null) {
            throw new IllegalArgumentException("claim and action are required");
        }
        if (!enabledForTenant(tenantContext) || !"escalate_dispute".equals(action.actionType())) {
            return;
        }
        Map<String, Object> payload = basePayload(tenantContext, claim, "disputed_claim");
        payload.put("resolution_action_id", action.id().toString());
        payload.put("action_type", action.actionType());
        payload.put("action_payload", action.payload());
        client.createException(payload);
    }

    private boolean enabledForTenant(TenantContext tenantContext) {
        return Boolean.TRUE.equals(properties.enabled())
                && tenantService.enabledTenant(tenantContext.tenantId(), INTEGRATION_NAME).isPresent();
    }

    private Map<String, Object> basePayload(TenantContext tenantContext, ClaimCase claim, String exceptionType) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("exception_type", exceptionType);
        payload.put("tenant_id", tenantContext.tenantId().toString());
        payload.put("claim_id", claim.id().toString());
        payload.put("claim_number", claim.claimNumber());
        payload.put("case_type", claim.caseType());
        payload.put("status", claim.status());
        payload.put("priority", claim.priority());
        payload.put("summary", claim.summary());
        return payload;
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }
}
