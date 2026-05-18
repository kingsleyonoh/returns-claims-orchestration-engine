# Core Environment Configuration

## What it establishes

Runtime environment values are exposed through Spring Boot configuration and typed `claims.*` properties for database, Redis, sessions, tenant defaults, local storage, optional integrations, and observability.

## Files

- `src/main/resources/application.yml` — maps PRD §14 environment variables into Spring Boot and `claims.*` configuration with local-safe defaults.
- `.env.example` — documents safe placeholder values for local development without committing secrets.
- `src/main/java/com/klevar/claims/common/config/ClaimsRuntimeProperties.java` — typed configuration properties bound from the `claims.*` namespace.
- `src/main/java/com/klevar/claims/ClaimsApplication.java` — enables configuration-properties scanning for the application base package.
- `src/test/java/com/klevar/claims/common/config/ClaimsRuntimePropertiesTest.java` — verifies binding, optional-integration defaults, PRD env-var coverage, and safe placeholders.

## When to read this

Before writing any code that:

- Reads application environment variables or `claims.*` runtime configuration.
- Adds an optional integration, feature flag, or connector setting.
- Uses local filesystem storage paths for evidence or exports.
- Adds session, tenant-default, metrics, logging, or OpenTelemetry behavior.

## Contract

- Use `ClaimsRuntimeProperties` for application-owned configuration instead of reading environment variables directly in domain services.
- Optional portfolio integrations must default to disabled and must not be required for local startup.
- Secret-like values belong in environment variables or gitignored local env files; tracked files may only contain safe placeholders.
- `.env.example` documents required keys only with placeholder values and host ports that match Docker Compose defaults.
- Future validation rules should validate `ClaimsRuntimeProperties` rather than duplicating raw env parsing.

## Cross-references

- PRD §6 Connectors.
- PRD §10b Performance & Observability.
- PRD §14 Env Vars.
- `.agent/knowledge/foundation/local-docker-compose.md` — host port and local service contracts.
- `.agent/rules/CODING_STANDARDS_SECURITY.md` — hardcoded-secret and env-file handling.
