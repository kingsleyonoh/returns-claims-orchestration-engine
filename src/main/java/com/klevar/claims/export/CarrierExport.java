package com.klevar.claims.export;

import java.time.Instant;
import java.util.UUID;

public record CarrierExport(UUID id, UUID tenantId, UUID caseId, String carrier, String format,
        String status, String filePath, String payloadSnapshot, Instant submittedAt,
        String failureReason, Instant createdAt, Instant updatedAt) {
}
