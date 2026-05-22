package com.klevar.claims.evidence;

import java.util.List;

public record EvidenceChecklist(List<String> requiredEvidenceTypes, List<EvidenceChecklistItem> items) {
}
