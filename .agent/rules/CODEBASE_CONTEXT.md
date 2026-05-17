# Returns & Claims Orchestration Engine — Codebase Context

> Last updated: 2026-05-17
> Template synced: 2026-05-17

## Tech Stack

| Layer | Technology |
|-------|-----------|
| Language | Java 21 |
| Framework | Spring Boot 3.4, Spring Web MVC, Spring Validation, Spring Security |
| UI | Thymeleaf, HTMX, Tailwind CSS, Alpine.js |
| Database | PostgreSQL 16 |
| Migrations | Flyway |
| Streams / Jobs | Redis 7 Streams, Spring Scheduler, persisted DB locks |
| Testing | JUnit 5, AssertJ, Testcontainers, WireMock, Playwright |
| Observability | Micrometer, Prometheus endpoint, OpenTelemetry traces, structured logs |
| Packaging | Docker, Docker Compose, Gradle |

## Project Structure

```text
returns-claims-orchestration-engine/
  build.gradle.kts
  settings.gradle.kts
  docker-compose.yml
  Dockerfile
  docs/
    returns-claims-orchestration-engine_prd.md
    progress.md
  src/main/java/com/klevar/claims/
    ClaimsApplication.java
    tenant/ auth/ shipment/ claim/ carrier/ evidence/ export/
    resolution/ integration/ notification/ workflow/ audit/ common/
  src/main/resources/
    db/migration/ templates/ static/
  src/test/java/com/klevar/claims/
  tests/playwright/
```

## Key Modules

> Modules live in `.agent/knowledge/modules/` — one file per module. See `modules/_index.md`.

## Database Schema

| Table | Purpose | Key Fields |
|-------|---------|-----------|
| `tenants` | Tenant identity and API-key root | `id`, `slug`, `api_key_hash`, `timezone`, `default_currency` |
| `tenant_users` | Tenant users and roles | `tenant_id`, `email`, `role`, `password_hash` |
| `carrier_accounts` | Tenant carrier settings and evidence/export defaults | `tenant_id`, `carrier`, `claim_deadline_days`, `evidence_requirements` |
| `shipments` | Shipment records and current status | `tenant_id`, `carrier`, `tracking_number`, `current_status` |
| `shipment_events` | Normalized tracking events and deduplication | `shipment_id`, `status`, `occurred_at`, `dedup_key` |
| `claim_cases` | Owned return/claim cases | `shipment_id`, `case_type`, `status`, `priority`, deadlines, amounts |
| `evidence_items` | Evidence metadata and local/S3 storage refs | `case_id`, `evidence_type`, `storage_ref`, `content_hash` |
| `resolution_actions` | Idempotent customer/carrier resolution actions | `case_id`, `action_type`, `idempotency_key`, `status` |
| `carrier_exports` | Carrier CSV/JSON export packets | `case_id`, `carrier`, `format`, `status`, `file_path` |
| `integration_settings` | Feature flags/config for optional ecosystem edges | `tenant_id`, `integration_name`, `enabled`, `config` |
| `ingestion_cursors` | Delivery Gateway stream/backfill cursors | `tenant_id`, `source_name`, `consumer_group`, `last_message_id` |
| `notification_outbox` | Notification Hub outbound events | `event_type`, `event_id`, `status`, `attempts` |
| `workflow_triggers` | Workflow Engine trigger state | `case_id`, `trigger_type`, `external_execution_id` |
| `audit_log` | Tenant-scoped entity audit trail | `entity_type`, `entity_id`, `action`, before/after state |

## External Integrations

| Service | Purpose | Auth Method |
|---------|---------|------------|
| Delivery Gateway | Consume Redis `tracking:events`; REST backfill shipment/event history | `X-API-Key`, Redis URL |
| Notification Hub | Send case lifecycle events | API key |
| Workflow Automation Engine | Start escalation/resolution playbooks | API key |
| Dispute Resolution Workbench | Open rejected/disputed claim exceptions | API key |

## Environment Variables

| Variable | Purpose | Source |
|----------|---------|--------|
| `APP_ENV`, `PORT`, `LOG_LEVEL` | Runtime profile, port, logging | PRD §14 |
| `DATABASE_URL`, `REDIS_URL` | PostgreSQL and Redis connectivity | PRD §14 |
| `SESSION_SECRET`, `API_KEY_PEPPER` | Session/API key security | PRD §14 |
| `SELF_REGISTRATION_ENABLED` | Registration feature flag | PRD §14 |
| `DEFAULT_TENANT_TIMEZONE`, `DEFAULT_TENANT_CURRENCY` | Tenant defaults | PRD §14 |
| `LOCAL_STORAGE_PATH` | Local evidence/export storage | PRD §14 |
| `DELIVERY_GATEWAY_*` | Optional Delivery Gateway connector | PRD §6/§14 |
| `NOTIFICATION_HUB_*` | Optional Notification Hub connector | PRD §6/§14 |
| `WORKFLOW_ENGINE_*` | Optional Workflow Engine connector | PRD §6/§14 |
| `DISPUTE_WORKBENCH_*` | Optional Dispute Workbench connector | PRD §6/§14 |
| `OTEL_EXPORTER_OTLP_ENDPOINT`, `METRICS_ENABLED` | Observability | PRD §10b/§14 |

## Commands

| Action | Command |
|--------|---------|
| Dev server | `./gradlew bootRun` |
| Run tests | `./gradlew test` |
| Run tests (unit only) | `./gradlew test --tests "*UnitTest"` |
| Run tests (integration only) | `./gradlew test --tests "*IntegrationTest"` |
| Lint/check | `./gradlew check` |
| Build | `./gradlew build` |
| Migrate DB | `./gradlew flywayMigrate` |
| E2E tests | `npx playwright test` |
| Start infra | `docker compose up -d postgres redis` |
| Stop infra | `docker compose down` |
| Check infra | `docker compose ps` |

## Tenant Model

- Tenant context is resolved from `X-API-Key` for API calls and from session for UI calls.
- All tenant-owned tables include `tenant_id`; every repository/service method must accept or derive tenant context.
- Seed and test fixtures must include at least two tenants with distinct identity data.

## Key Patterns & Conventions

> Patterns live in `.agent/knowledge/patterns/` — one file per pattern. See `patterns/_index.md`.

## Gotchas & Lessons Learned

> Gotchas live in `.agent/knowledge/gotchas/` — one file per gotcha. See `gotchas/_index.md`.

## Shared Foundation (MUST READ before any implementation)

> Foundation primitives live in `.agent/knowledge/foundation/` — one file per primitive. See `foundation/_index.md`.

## Deep References

| Topic | Where to look |
|-------|--------------|
| Tenant/auth | `src/main/java/com/klevar/claims/tenant/`, `auth/` |
| Shipments/events | `src/main/java/com/klevar/claims/shipment/` |
| Claims | `src/main/java/com/klevar/claims/claim/` |
| Carrier policy | `src/main/java/com/klevar/claims/carrier/` |
| Evidence | `src/main/java/com/klevar/claims/evidence/` |
| Exports | `src/main/java/com/klevar/claims/export/` |
| Resolution actions | `src/main/java/com/klevar/claims/resolution/` |
| Integrations | `src/main/java/com/klevar/claims/integration/`, `notification/`, `workflow/` |
| Background jobs | `src/main/java/com/klevar/claims/*/jobs/` |
| Database migrations | `src/main/resources/db/migration/` |
| UI templates | `src/main/resources/templates/` |
| Static assets | `src/main/resources/static/` |
| Unit/integration tests | `src/test/java/com/klevar/claims/` |
| E2E tests | `tests/playwright/` |
