package com.klevar.claims.evidence;

import java.time.Instant;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

record EvidenceValues(String evidenceType, String title, Instant capturedAt, String payload, String fileName,
        String contentType, String contentBase64) {
    static EvidenceValues from(CreateEvidenceCommand command, ObjectMapper objectMapper) {
        if (command == null) {
            throw new IllegalArgumentException("command is required");
        }
        return new EvidenceValues(normalize(command.evidenceType()), command.title().strip(), command.capturedAt(),
                json(command.payload(), objectMapper), command.fileName(), command.contentType(), command.contentBase64());
    }

    private static String json(String payload, ObjectMapper objectMapper) {
        try {
            JsonNode node = objectMapper.readTree(payload == null || payload.isBlank() ? "{}" : payload);
            if (!node.isObject()) {
                throw new IllegalArgumentException("payload must be a JSON object");
            }
            if (node.has("_file")) {
                throw new IllegalArgumentException("payload._file is reserved for server-managed file metadata");
            }
            return node.toString();
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("payload must be valid JSON");
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }
}
