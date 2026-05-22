# Local Docker Compose Infrastructure

## What it establishes

The local development stack is defined by Docker Compose with three services: the Spring Boot app container, PostgreSQL 16, and Redis 7.

## Files

- `docker-compose.yml` — local Compose stack with `app`, `postgres`, and `redis` services.
- `.env.local` — gitignored local override file for Compose variables.
- `Dockerfile` — production-like Spring Boot image used by the local `app` service, including Gradle wrapper CRLF normalization for Linux builds.
- `src/test/java/com/klevar/claims/LocalDockerComposeInfrastructureTest.java` — assertions for required services, internal host wiring, configurable secret placeholders, ports, and health checks.

## When to read this

Before writing any code that:

- Changes local infrastructure, service names, ports, health checks, or volumes.
- Expects PostgreSQL or Redis hostnames from inside the Compose network.
- Adds Spring Boot configuration that depends on local database or Redis connection variables.
- Updates onboarding commands for running the local stack.

## Contract

- The Compose service names are stable: `app`, `postgres`, and `redis`.
- Containers communicate over internal hostnames `postgres:5432` and `redis:6379`.
- Host ports are configurable and default to `APP_PORT=8080`, `POSTGRES_PORT=15432`, and `REDIS_PORT=16379` to avoid collisions with developer-installed PostgreSQL/Redis.
- Secrets and password-like values must remain configurable through environment variables or gitignored `.env.local`; tracked files may only use placeholder defaults.
- `postgres` and `redis` must keep health checks so `app` can wait for healthy dependencies.
- The Docker build stage must normalize `gradlew` line endings before invoking it so Windows-created worktrees still build in Linux containers.

## Cross-references

- PRD §10 Deployment.
- PRD §14 Env Vars.
- `.agent/rules/CODING_STANDARDS_SECURITY.md` — hardcoded secrets and env-file handling.
