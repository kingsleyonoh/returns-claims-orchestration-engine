package com.klevar.claims.common.api;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

    private final Clock clock;

    public ApiExceptionHandler(Clock clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.clock = clock;
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException exception,
            WebRequest request) {
        List<ApiErrorResponse.ValidationError> errors = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(ApiExceptionHandler::toValidationError)
                .toList();
        return badRequest("VALIDATION_FAILED", "Request validation failed", request, errors);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiErrorResponse> handleBindException(BindException exception, WebRequest request) {
        List<ApiErrorResponse.ValidationError> errors = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(ApiExceptionHandler::toValidationError)
                .toList();
        return badRequest("VALIDATION_FAILED", "Request validation failed", request, errors);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(
            MissingServletRequestParameterException exception,
            WebRequest request) {
        var error = new ApiErrorResponse.ValidationError(
                exception.getParameterName(),
                "MissingServletRequestParameter",
                exception.getMessage());
        return badRequest(
                "MISSING_REQUEST_PARAMETER",
                "Required request parameter is missing",
                request,
                List.of(error));
    }

    private ResponseEntity<ApiErrorResponse> badRequest(
            String code,
            String message,
            WebRequest request,
            List<ApiErrorResponse.ValidationError> validationErrors) {
        return ResponseEntity.badRequest().body(ApiErrorResponse.of(
                Instant.now(clock),
                HttpStatus.BAD_REQUEST.value(),
                code,
                message,
                requestPath(request),
                validationErrors));
    }

    private static ApiErrorResponse.ValidationError toValidationError(FieldError fieldError) {
        return new ApiErrorResponse.ValidationError(
                fieldError.getField(),
                fieldError.getCode(),
                fieldError.getDefaultMessage());
    }

    private static String requestPath(WebRequest request) {
        if (request instanceof ServletWebRequest servletWebRequest) {
            return servletWebRequest.getRequest().getRequestURI();
        }
        return "unknown";
    }
}
