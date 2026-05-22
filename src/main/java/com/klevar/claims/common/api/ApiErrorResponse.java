package com.klevar.claims.common.api;

import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

public record ApiErrorResponse(
        @JsonFormat(shape = JsonFormat.Shape.STRING) Instant timestamp,
        int status,
        String code,
        String message,
        String path,
        List<ValidationError> validationErrors) {

    public ApiErrorResponse {
        validationErrors = validationErrors == null ? List.of() : List.copyOf(validationErrors);
    }

    public static ApiErrorResponse of(
            Instant timestamp,
            int status,
            String code,
            String message,
            String path,
            List<ValidationError> validationErrors) {
        return new ApiErrorResponse(timestamp, status, code, message, path, validationErrors);
    }

    public record ValidationError(String field, String code, String message) {
    }
}
