package com.klevar.claims.evidence;

import java.time.Instant;
import java.util.UUID;

public record EvidenceItem(UUID id, UUID tenantId, UUID caseId, String evidenceType, String title,
        String storageRef, String contentHash, Instant capturedAt, String payload,
        Instant createdAt, Instant updatedAt) {
}
