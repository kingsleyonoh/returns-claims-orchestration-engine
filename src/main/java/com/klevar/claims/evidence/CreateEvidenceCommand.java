package com.klevar.claims.evidence;

import java.time.Instant;

public record CreateEvidenceCommand(String evidenceType, String title, Instant capturedAt, String payload,
        String fileName, String contentType, String contentBase64) {
}
