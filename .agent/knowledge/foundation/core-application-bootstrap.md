# Core Application Bootstrap

## What it establishes

The Spring Boot application starts from `com.klevar.claims`, scans the project base package explicitly, shuts down gracefully, and exposes a UTC `Clock` bean for dependency injection.

## Files

- `src/main/java/com/klevar/claims/ClaimsApplication.java` — production entrypoint and explicit component-scan base package.
- `src/main/java/com/klevar/claims/common/ApplicationClockConfiguration.java` — shared UTC `Clock` bean, overrideable by tests or specialized configurations.
- `src/main/resources/application.yml` — application identity, port binding, and graceful shutdown policy.
- `src/test/java/com/klevar/claims/ClaimsApplicationStartupTest.java` — startup/base-package/graceful-shutdown assertions.
- `src/test/java/com/klevar/claims/common/ApplicationClockConfigurationTest.java` — dependency-injection clock assertions.

## When to read this

Before writing any code that:

- Adds Spring components under `com.klevar.claims` and relies on component scanning.
- Needs current time or timestamps and should inject `Clock` instead of calling `Instant.now()` directly.
- Changes startup, shutdown, or application-level Spring Boot configuration.

## Contract

- Keep application components under the `com.klevar.claims` package tree so the explicit scan base reaches them.
- Inject `Clock` into services that need current time; do not call system time directly in domain code.
- Tests and specialized configurations may provide their own `Clock`; `ApplicationClockConfiguration` must remain conditional on a missing `Clock` bean.
- Preserve `server.shutdown: graceful` and the shutdown phase timeout unless a later operations-hardening task intentionally changes the lifecycle policy.

## Cross-references

- PRD §9 Project Structure.
- PRD §10 Deployment.
- PRD §14 Env Vars.
