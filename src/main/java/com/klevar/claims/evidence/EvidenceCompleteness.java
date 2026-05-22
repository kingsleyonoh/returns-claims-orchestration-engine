package com.klevar.claims.evidence;

import java.util.List;

public record EvidenceCompleteness(int requiredCount, int attachedRequiredCount, int score) {
    static EvidenceCompleteness from(List<String> requiredTypes, List<EvidenceItem> items) {
        int required = requiredTypes.size();
        long attached = requiredTypes.stream()
                .filter(type -> items.stream().anyMatch(item -> type.equals(item.evidenceType())))
                .count();
        int score = required == 0 ? 100 : (int) ((attached * 100) / required);
        return new EvidenceCompleteness(required, Math.toIntExact(attached), score);
    }
}
