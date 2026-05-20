package com.klevar.claims.evidence;

import java.util.Base64;
import java.util.Locale;
import java.util.Set;

final class EvidenceFileUpload {

    private static final int MAX_FILE_BYTES = 5 * 1024 * 1024;
    private static final int MAX_CONTENT_BASE64_LENGTH = ((MAX_FILE_BYTES + 2) / 3) * 4;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png", "text/plain");

    private EvidenceFileUpload() {
    }

    static EvidenceFileStorage.StoreEvidenceFileCommand from(EvidenceValues values) {
        if (values.contentBase64() == null) {
            return null;
        }
        if (values.contentBase64().isBlank()) {
            throw new IllegalArgumentException("contentBase64 must not be blank when provided");
        }
        if (values.fileName() == null || values.fileName().isBlank()) {
            throw new IllegalArgumentException("fileName is required when contentBase64 is provided");
        }
        String contentType = normalizeContentType(values.contentType());
        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("contentType is not supported for evidence uploads");
        }
        if (values.contentBase64().length() > MAX_CONTENT_BASE64_LENGTH) {
            throw new IllegalArgumentException("evidence file exceeds maximum size of 5 MiB");
        }
        byte[] bytes = decodeBase64(values.contentBase64());
        if (bytes.length > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("evidence file exceeds maximum size of 5 MiB");
        }
        return new EvidenceFileStorage.StoreEvidenceFileCommand(values.fileName(), contentType, bytes);
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            throw new IllegalArgumentException("contentType is required when contentBase64 is provided");
        }
        return contentType.strip().toLowerCase(Locale.ROOT);
    }

    private static byte[] decodeBase64(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("contentBase64 must be valid Base64", ex);
        }
    }
}
