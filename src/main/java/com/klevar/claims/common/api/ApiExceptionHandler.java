package com.klevar.claims.common.api;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import jakarta.servlet.ServletException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.klevar.claims.integration.DisputeWorkbenchException;
import com.klevar.claims.tenant.TenantAuthenticationException;
import com.klevar.claims.tenant.TenantAuthorizationException;
import com.klevar.claims.tenant.TenantRegistrationConflictException;
import com.klevar.claims.tenant.TenantRegistrationDisabledException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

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
                ErrorSanitizer.sanitize(exception.getMessage(), "Required request parameter is missing"));
        return badRequest(
                "MISSING_REQUEST_PARAMETER",
                "Required request parameter is missing",
                request,
                List.of(error));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableMessage(
            HttpMessageNotReadableException exception,
            WebRequest request) {
        return badRequest("INVALID_REQUEST", "Malformed request body", request, List.of());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception,
            WebRequest request) {
        return badRequest("INVALID_REQUEST", "Invalid request parameter", request, List.of());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException exception, WebRequest request) {
        return badRequest(
                "INVALID_REQUEST",
                ErrorSanitizer.sanitize(exception.getMessage(), "Invalid request"),
                request,
                List.of());
    }

    @ExceptionHandler(TenantAuthenticationException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantAuthentication(
            TenantAuthenticationException exception,
            WebRequest request) {
        return error(
                HttpStatus.UNAUTHORIZED,
                "AUTHENTICATION_REQUIRED",
                ErrorSanitizer.sanitize(exception.getMessage(), "Authentication required"),
                request);
    }

    @ExceptionHandler(TenantAuthorizationException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantAuthorization(
            TenantAuthorizationException exception,
            WebRequest request) {
        return error(
                HttpStatus.FORBIDDEN,
                "TENANT_ACCESS_DENIED",
                ErrorSanitizer.sanitize(exception.getMessage(), "Access denied"),
                request);
    }

    @ExceptionHandler(TenantRegistrationDisabledException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantRegistrationDisabled(
            TenantRegistrationDisabledException exception,
            WebRequest request) {
        return error(
                HttpStatus.FORBIDDEN,
                "TENANT_REGISTRATION_DISABLED",
                ErrorSanitizer.sanitize(exception.getMessage(), "Tenant registration is disabled"),
                request);
    }

    @ExceptionHandler(TenantRegistrationConflictException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantRegistrationConflict(
            TenantRegistrationConflictException exception,
            WebRequest request) {
        return error(
                HttpStatus.CONFLICT,
                "TENANT_REGISTRATION_CONFLICT",
                ErrorSanitizer.sanitize(exception.getMessage(), "Tenant registration conflict"),
                request);
    }

    @ExceptionHandler(TenantResourceConflictException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantResourceConflict(
            TenantResourceConflictException exception,
            WebRequest request) {
        return error(
                HttpStatus.CONFLICT,
                "TENANT_RESOURCE_CONFLICT",
                ErrorSanitizer.sanitize(exception.getMessage(), "Resource conflict"),
                request);
    }

    @ExceptionHandler(TenantResourceNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleTenantResourceNotFound(
            TenantResourceNotFoundException exception,
            WebRequest request) {
        return error(
                HttpStatus.NOT_FOUND,
                "TENANT_RESOURCE_NOT_FOUND",
                ErrorSanitizer.sanitize(exception.getMessage(), "Resource not found"),
                request);
    }

    @ExceptionHandler(DisputeWorkbenchException.class)
    public ResponseEntity<ApiErrorResponse> handleDisputeWorkbench(
            DisputeWorkbenchException exception,
            WebRequest request) {
        return error(
                HttpStatus.BAD_GATEWAY,
                "DISPUTE_WORKBENCH_FAILED",
                ErrorSanitizer.sanitize(exception.getMessage(), "Dispute Workbench request failed"),
                request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception exception, WebRequest request) throws Exception {
        if (exception instanceof ErrorResponse || exception instanceof ServletException) {
            throw exception;
        }
        LOGGER.error("Unhandled exception on path {}: {}",
                ErrorSanitizer.sanitize(requestPath(request), "unknown"),
                ErrorSanitizer.safeExceptionMessage(exception, exception.getClass().getSimpleName()));
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "An unexpected error occurred", request);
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

    private ResponseEntity<ApiErrorResponse> error(
            HttpStatus status,
            String code,
            String message,
            WebRequest request) {
        return ResponseEntity.status(status).body(ApiErrorResponse.of(
                Instant.now(clock),
                status.value(),
                code,
                message,
                requestPath(request),
                List.of()));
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
