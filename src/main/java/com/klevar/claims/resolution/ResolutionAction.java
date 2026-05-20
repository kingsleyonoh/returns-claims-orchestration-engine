package com.klevar.claims.resolution;

import java.time.Instant;
import java.util.UUID;

public record ResolutionAction(UUID id, UUID tenantId, UUID caseId, String actionType, String status,
        String idempotencyKey, String payload, String result, Instant runAfter,
        Instant createdAt, Instant updatedAt) {
}
