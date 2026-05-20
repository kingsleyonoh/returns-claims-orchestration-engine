package com.klevar.claims.evidence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record CreateEvidenceCommand(String evidenceType, String title, Instant capturedAt, String payload,
        String fileName, String contentType, String contentBase64) {
}

record EvidenceItem(UUID id, UUID tenantId, UUID caseId, String evidenceType, String title,
        String storageRef, String contentHash, Instant capturedAt, String payload,
        Instant createdAt, Instant updatedAt) {
}

record EvidenceList(UUID claimId, List<EvidenceItem> items, EvidenceChecklist checklist,
        EvidenceCompleteness completeness) {
}

record EvidenceChecklist(List<String> requiredEvidenceTypes, List<EvidenceChecklistItem> items) {
}

record EvidenceChecklistItem(String evidenceType, boolean attached) {
}

record EvidenceCompleteness(int requiredCount, int attachedRequiredCount, int score) {
    static EvidenceCompleteness from(List<String> requiredTypes, List<EvidenceItem> items) {
        int required = requiredTypes.size();
        long attached = requiredTypes.stream()
                .filter(type -> items.stream().anyMatch(item -> type.equals(item.evidenceType())))
                .count();
        int score = required == 0 ? 100 : (int) ((attached * 100) / required);
        return new EvidenceCompleteness(required, Math.toIntExact(attached), score);
    }
}
