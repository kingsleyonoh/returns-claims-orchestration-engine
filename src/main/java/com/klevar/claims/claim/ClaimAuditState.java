package com.klevar.claims.claim;

import java.util.Map;

final class ClaimAuditState {

    private ClaimAuditState() {
    }

    static Map<String, Object> from(ClaimCase claim) {
        return Map.ofEntries(
                Map.entry("claimNumber", claim.claimNumber()),
                Map.entry("shipmentId", value(claim.shipmentId())),
                Map.entry("caseType", claim.caseType()),
                Map.entry("status", claim.status()),
                Map.entry("priority", claim.priority()),
                Map.entry("ownerUserId", value(claim.ownerUserId())),
                Map.entry("currency", claim.currency()),
                Map.entry("summary", claim.summary()),
                Map.entry("classification", value(claim.classification())),
                Map.entry("customerDeadlineAt", value(claim.customerDeadlineAt())),
                Map.entry("carrierDeadlineAt", value(claim.carrierDeadlineAt())),
                Map.entry("estimatedAmount", value(claim.estimatedAmount())),
                Map.entry("refundAmount", value(claim.refundAmount())),
                Map.entry("reimbursementAmount", value(claim.reimbursementAmount())),
                Map.entry("resolutionSummary", value(claim.resolutionSummary())));
    }

    private static Object value(Object value) {
        return value == null ? "" : value;
    }
}
