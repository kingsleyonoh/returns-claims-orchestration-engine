# Core Environment Configuration

## What it establishes

Runtime environment values are exposed through Spring Boot configuration and typed, validated `claims.*` properties for database, Redis, sessions, tenant defaults, local storage, optional integrations, and observability.

## Files

- `src/main/resources/application.yml` — maps PRD §14 environment variables into Spring Boot and `claims.*` configuration with local-safe defaults.
- `.env.example` — documents safe placeholder values for local development without committing secrets.
- `src/main/java/com/klevar/claims/common/config/ClaimsRuntimeProperties.java` — typed configuration properties bound from the `claims.*` namespace, with startup validation for required secrets, URL schemes, booleans, tenant defaults, and enabled optional integration API keys.
- `src/main/java/com/klevar/claims/ClaimsApplication.java` — enables configuration-properties scanning for the application base package.
- `src/test/java/com/klevar/claims/common/config/ClaimsRuntimePropertiesTest.java` — verifies binding, optional-integration defaults, PRD env-var coverage, and safe placeholders.
- `src/test/java/com/klevar/claims/common/config/ClaimsRuntimePropertiesValidationTest.java` — verifies configuration fails fast for missing required values and malformed env-driven settings.

## When to read this

Before writing any code that:

- Reads application environment variables or `claims.*` runtime configuration.
- Adds an optional integration, feature flag, or connector setting.
- Uses local filesystem storage paths for evidence or exports.
- Adds session, tenant-default, metrics, logging, or OpenTelemetry behavior.

## Contract

- Use `ClaimsRuntimeProperties` for application-owned configuration instead of reading environment variables directly in domain services.
- `ClaimsRuntimeProperties` is the single startup validation boundary for application-owned env vars; do not duplicate raw env parsing in downstream modules.
- Optional portfolio integrations must default to disabled and must not be required for local startup; when enabled, their API keys must be supplied through env-backed configuration.
- Secret-like values belong in environment variables or gitignored local env files; tracked files may only contain safe placeholders.
- `.env.example` documents required keys only with placeholder values and host ports that match Docker Compose defaults.

## Cross-references

- PRD §6 Connectors.
- PRD §10b Performance & Observability.
- PRD §14 Env Vars.
- `.agent/knowledge/foundation/local-docker-compose.md` — host port and local service contracts.
- `.agent/rules/CODING_STANDARDS_SECURITY.md` — hardcoded-secret and env-file handling.
