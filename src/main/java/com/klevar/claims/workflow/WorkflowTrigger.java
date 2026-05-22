package com.klevar.claims.workflow;

import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;

public record WorkflowTrigger(
        UUID id,
        UUID tenantId,
        UUID caseId,
        String triggerType,
        String status,
        JsonNode payload,
        String externalExecutionId) {
}
