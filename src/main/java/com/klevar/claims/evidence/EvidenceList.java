package com.klevar.claims.evidence;

import java.util.List;
import java.util.UUID;

public record EvidenceList(UUID claimId, List<EvidenceItem> items, EvidenceChecklist checklist,
        EvidenceCompleteness completeness) {
}
