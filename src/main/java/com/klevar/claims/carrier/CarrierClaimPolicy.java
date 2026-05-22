package com.klevar.claims.carrier;

import java.util.List;

public record CarrierClaimPolicy(
        String carrier,
        String caseType,
        List<String> requiredEvidenceTypes,
        String claimDeadlineRule,
        String exportTemplate,
        List<String> defaultResolutionActions,
        List<String> autoEscalationRules) {

    public CarrierClaimPolicy {
        if (isBlank(carrier) || isBlank(caseType) || isBlank(claimDeadlineRule) || isBlank(exportTemplate)) {
            throw new IllegalArgumentException("carrier, caseType, claimDeadlineRule and exportTemplate are required");
        }
        requiredEvidenceTypes = List.copyOf(requiredEvidenceTypes);
        defaultResolutionActions = List.copyOf(defaultResolutionActions);
        autoEscalationRules = List.copyOf(autoEscalationRules);
        if (requiredEvidenceTypes.isEmpty() || defaultResolutionActions.isEmpty() || autoEscalationRules.isEmpty()) {
            throw new IllegalArgumentException("policy evidence, actions and escalation rules are required");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
