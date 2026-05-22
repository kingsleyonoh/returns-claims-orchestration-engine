package com.klevar.claims.claim;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record ClaimCase(
        UUID id,
        UUID tenantId,
        UUID shipmentId,
        String claimNumber,
        String caseType,
        String status,
        String priority,
        UUID ownerUserId,
        Instant carrierDeadlineAt,
        Instant customerDeadlineAt,
        BigDecimal estimatedAmount,
        BigDecimal refundAmount,
        BigDecimal reimbursementAmount,
        String currency,
        String summary,
        String classification,
        String resolutionSummary,
        Instant createdAt,
        Instant updatedAt) {
}
