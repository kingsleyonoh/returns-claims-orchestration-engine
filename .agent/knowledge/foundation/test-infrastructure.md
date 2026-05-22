# Test Infrastructure

## What it establishes

The project test stack uses JUnit 5 and AssertJ through Gradle, Testcontainers for live PostgreSQL/Redis integration tests, WireMock for optional third-party HTTP connector tests, and Playwright for browser smoke tests.

## Files

- `build.gradle.kts` — JUnit Platform, explicit AssertJ/JUnit dependencies, Testcontainers, WireMock, and split `unitTest` / `integrationTest` Gradle tasks.
- `src/test/java/com/klevar/claims/support/TwoTenantFixture.java` — two distinct tenant fixture identities for tenant-isolation tests.
- `src/test/java/com/klevar/claims/support/TestcontainersPostgresRedisIntegrationTest.java` — live PostgreSQL 16 and Redis 7 Testcontainers proof.
- `src/test/java/com/klevar/claims/integration/WireMockConnectorInfrastructureTest.java` — WireMock optional-connector success/failure proof.
- `package.json`, `playwright.config.ts`, `tests/playwright/browser-smoke.spec.ts` — Playwright smoke-test harness.

## When to read this

Before writing any code that:

- Adds JUnit tests, Gradle test tasks, or test dependencies.
- Touches tenant-scoped data and needs two-tenant isolation fixtures.
- Tests PostgreSQL, Redis, or connector behavior.
- Adds or changes Playwright smoke tests.

## Contract

- Use JUnit 5 and AssertJ for JVM tests; keep `useJUnitPlatform()` on all test tasks.
- Use real PostgreSQL/Redis through Testcontainers for integration tests; do not mock local infrastructure.
- Tenant-scoped tests must use at least two tenants with distinct literal values and must prove tenant A cannot observe tenant B data.
- Mock only optional external HTTP services through WireMock; do not mock application-owned APIs or local infrastructure.
- Playwright tests live under `tests/playwright/` and run with `npx playwright test` / `npm run test:e2e`.

## Cross-references

- PRD §3 Tech Stack.
- PRD §13 Phase 1 foundation test expectations.
- `.agent/rules/CODING_STANDARDS_TESTING.md`.
- `.agent/rules/CODING_STANDARDS_TESTING_LIVE.md`.
- `.agent/rules/CODING_STANDARDS_TESTING_E2E.md`.
