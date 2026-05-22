# API Error Handling

## What it establishes

Spring MVC controllers share a single JSON error envelope for validation and request-shape failures.

## Files

- `src/main/java/com/klevar/claims/common/api/ApiErrorResponse.java` — response body shape with timestamp, status, code, message, path, and validation errors.
- `src/main/java/com/klevar/claims/common/api/ApiExceptionHandler.java` — `@RestControllerAdvice` wired through component scanning for validation and missing-parameter failures.
- `src/test/java/com/klevar/claims/common/api/ApiExceptionHandlerTest.java` — MockMvc proof for valid pass-through, body validation errors, and missing query parameters.

## When to read this

Before writing any code that:

- Adds a Spring MVC REST controller.
- Adds request DTO validation or query-parameter validation.
- Handles API exceptions or changes the client-facing error response shape.

## Contract

- Controllers should validate request DTOs with Jakarta Validation annotations and allow `ApiExceptionHandler` to format failures.
- Validation failures return HTTP 400 with code `VALIDATION_FAILED` and a `validationErrors[]` list.
- Missing required query parameters return HTTP 400 with code `MISSING_REQUEST_PARAMETER` and the same envelope shape.
- Error timestamps use the shared injectable UTC `Clock`.
- Do not leak stack traces, exception class names, secrets, or tenant-specific literals in client-facing API errors.

## Cross-references

- PRD §2 Architecture Principles.
- PRD §8b API Endpoints.
- `.agent/rules/CODING_STANDARDS_DOMAIN.md` — Error Response Standards.
- `.agent/knowledge/foundation/core-application-bootstrap.md` — application component scanning and clock bean.
