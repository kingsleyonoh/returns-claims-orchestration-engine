# Observability Foundation

## What it establishes

Operational readiness, Prometheus metrics, OpenTelemetry trace export configuration, and request-scoped structured logging context are first-class application surfaces.

## Files

- `src/main/java/com/klevar/claims/operations/ReadinessService.java` — checks PostgreSQL and Redis dependency reachability for readiness.
- `src/main/java/com/klevar/claims/operations/ReadinessApiController.java` — exposes `GET /api/ready` without tenant credentials.
- `src/main/java/com/klevar/claims/operations/MetricsApiController.java` — exposes `GET /api/metrics` using the Prometheus registry.
- `src/main/java/com/klevar/claims/observability/ObservabilityMetrics.java` — canonical Micrometer counters/gauges for claims, tracking ingestion, dedupe, deadlines, exports, notifications, and workflow failures.
- `src/main/java/com/klevar/claims/observability/StructuredLoggingContextFilter.java` — maps request context to MDC keys for logs.
- `src/main/resources/application.yml` — logging pattern plus OpenTelemetry tracing endpoint/sampling configuration.
- `src/test/java/com/klevar/claims/operations/OperationsObservabilityApiIntegrationTest.java` — endpoint and metrics coverage against live PostgreSQL/Redis Testcontainers.
- `src/test/java/com/klevar/claims/observability/StructuredLoggingContextFilterTest.java` — MDC context coverage.

## When to read this

Before writing any code that:

- Adds a new operational endpoint or changes health/readiness/metrics behavior.
- Emits application metrics for domain services, jobs, or integrations.
- Changes OpenTelemetry, Micrometer, or logging configuration.
- Adds logs that should include tenant, case, shipment, integration, or idempotency context.

## Contract

- `GET /api/ready` must stay unauthenticated and return HTTP 200 only when PostgreSQL and Redis checks are both `UP`; dependency failures return `DOWN` with HTTP 503.
- `GET /api/metrics` must stay unauthenticated and expose Prometheus text from the production `PrometheusMeterRegistry`.
- New domain/job/integration counters should be added through `ObservabilityMetrics`, not scattered as ad-hoc meter names.
- Metrics tags must be low-cardinality; never tag metrics with tenant IDs, case IDs, shipment IDs, raw idempotency keys, or secrets.
- Request logs may include MDC context keys `tenant_id`, `tenant_slug`, `case_id`, `shipment_id`, `integration`, and `idempotency_key`; do not log raw API keys or credentials.
- OpenTelemetry configuration must read endpoints/sampling from environment-backed Spring configuration.

## Cross-references

- PRD §8b API Endpoints.
- PRD §10b Performance & Observability.
- PRD §14 Env Vars.
- `.agent/knowledge/foundation/core-environment-configuration.md` — env-backed configuration source.
- `.agent/rules/CODING_STANDARDS_DOMAIN.md` — logging and production-readiness rules.
