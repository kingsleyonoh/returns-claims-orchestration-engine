# Returns & Claims Orchestration Engine

A Java 21 / Spring Boot 3.4 operations console that turns delivery exceptions into owned return and carrier-claim cases. It can consume Delivery Gateway tracking events when enabled, but the MVP is standalone first: Manual shipment and claim workflows work without optional integrations.

## What it does

- Registers tenants and shows generated API keys once.
- Creates shipments manually or from Delivery Gateway tracking events.
- Opens claim cases for `failed_attempt`, `returned`, and `exception` events.
- Tracks owners, priorities, deadlines, evidence, resolution actions, exports, and audit history.
- Generates carrier-ready CSV/JSON export packets.
- Exposes health, readiness, Prometheus metrics, structured logging, and optional ecosystem connectors.

## Prerequisites

- Java 21
- Docker Desktop or Docker Engine with Compose
- Node.js 20+ for Playwright smoke tests
- Git Bash, PowerShell, or another shell that can run `./gradlew`

## Onboarding

1. Copy the safe example environment values for local work:

   ```bash
   cp .env.example .env.local
   ```

2. Start local PostgreSQL 16 and Redis 7:

   ```bash
   docker compose up -d postgres redis
   ```

3. Run the Spring Boot application from the host:

   ```bash
   ./gradlew bootRun
   ```

   Or run the application in Compose with the same local dependencies:

   ```bash
   docker compose up --build app
   ```

4. Open the app:

   - UI registration: `http://localhost:8080/register`
   - Health: `http://localhost:8080/api/health`
   - Readiness: `http://localhost:8080/api/ready`
   - Metrics: `http://localhost:8080/api/metrics`

5. Create a tenant and admin user through `/register`, then save the generated API key immediately. Only the API-key hash is stored and the raw key cannot be redisplayed.

6. Optional demo data seed, after PostgreSQL is running:

   ```bash
   ./gradlew seedDemoTenant
   ```

   The seed creates a demo tenant, admin user, DHL/DPD/GLS/manual carrier accounts, five shipments, and three claim cases. If `DEMO_TENANT_API_KEY` is not supplied, the command prints a generated demo API key once.

7. Configure carrier accounts, create a manual shipment or claim, attach evidence, and generate an export packet.

## Local run modes

| Mode | Command | Notes |
|---|---|---|
| Dependencies only | `docker compose up -d postgres redis` | Recommended for fast host-side `./gradlew bootRun`. |
| App in Docker | `docker compose up --build app` | Builds the Spring Boot image and waits for healthy PostgreSQL/Redis. |
| Stop stack | `docker compose down` | Add `-v` only when you intentionally want to delete local data volumes. |
| Inspect stack | `docker compose ps` | PostgreSQL defaults to host port `15432`; Redis defaults to `16379`. |

## Environment configuration

Tracked files only contain safe placeholders. Do not commit real secrets. Use `.env.example` as the documented contract and `.env.local` for local overrides.

### Core variables

| Variable | Purpose | Local default or example |
|---|---|---|
| `APP_ENV` | Runtime environment label | `local` |
| `PORT` | Spring Boot HTTP port | `8080` |
| `DATABASE_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:15432/returns_claims` |
| `REDIS_URL` | Redis URL | `redis://localhost:16379` |
| `SESSION_SECRET` | Server-side session secret | placeholder only in tracked files |
| `API_KEY_PEPPER` | Pepper for API-key hashing | placeholder only in tracked files |
| `SELF_REGISTRATION_ENABLED` | Enables `/register` and tenant registration | `true` locally |
| `DEFAULT_TENANT_TIMEZONE` | Tenant default timezone | `UTC` |
| `DEFAULT_TENANT_CURRENCY` | Tenant default currency | `USD` |
| `LOCAL_STORAGE_PATH` | Local evidence/export storage root | `./var/storage` |
| `METRICS_ENABLED` | Prometheus metrics toggle | `true` |
| `LOG_LEVEL` | Root log level | `INFO` |

### Secret handling

- Keep real values in local or platform-managed environment variables.
- `.env.local`, `.env`, and production env files must stay gitignored.
- Use placeholders such as `your-key-here` in documentation and `.env.example`.
- Do not paste production API keys, passwords, JWTs, or webhook secrets into docs, tests, seed data, screenshots, or `.yolo/` files.

## Testing

| Check | Command | What it covers |
|---|---|---|
| Full JVM suite | `./gradlew test` | Unit, integration, Testcontainers, WireMock, and Spring MVC coverage. |
| Gradle verification | `./gradlew check` | Full Gradle verification lifecycle. |
| Browser smoke tests | `npx playwright test` | Registration, manual claim intake, export generation, and API/UI smoke coverage against a running app. |
| CSS build | `npm run build:css` | Tailwind CSS generation for the Thymeleaf UI. |

For Playwright, start the app and local dependencies first unless the specific test starts its own server:

```bash
docker compose up -d postgres redis
./gradlew bootRun
npx playwright test
```

## Optional integrations

All ecosystem integrations are disabled by default so local setup does not require other portfolio services. Do not enable optional connectors unless you have local or sandbox endpoints and non-production credentials.

### Delivery Gateway

Purpose: consume normalized Redis stream tracking events and optionally backfill shipment timelines through REST.

Relevant variables:

- `DELIVERY_GATEWAY_ENABLED=false`
- `DELIVERY_GATEWAY_REDIS_URL=redis://localhost:16379`
- `DELIVERY_GATEWAY_STREAM=tracking:events`
- `DELIVERY_GATEWAY_CONSUMER_GROUP=returns-claims-engine`
- `DELIVERY_GATEWAY_API_URL=http://localhost:8081`
- `DELIVERY_GATEWAY_API_KEY=your-key-here`

When enabled, duplicate stream messages must remain idempotent and must not create duplicate claim cases.

### Notification Hub

Purpose: emit claim lifecycle events such as `claim.created`, `claim.export_generated`, and `claim.resolved`.

Relevant variables:

- `NOTIFICATION_HUB_ENABLED=false`
- `NOTIFICATION_HUB_URL=http://localhost:8090`
- `NOTIFICATION_HUB_API_KEY=your-key-here`

### Workflow Engine

Purpose: start deadline escalation and resolution-action playbooks.

Relevant variables:

- `WORKFLOW_ENGINE_ENABLED=false`
- `WORKFLOW_ENGINE_URL=http://localhost:8091`
- `WORKFLOW_ENGINE_API_KEY=your-key-here`
- `WORKFLOW_DEADLINE_ESCALATION_ID=placeholder-workflow-id`
- `WORKFLOW_RESOLUTION_ACTION_ID=placeholder-workflow-id`

### Dispute Workbench

Purpose: open exceptions for rejected or disputed claims.

Relevant variables:

- `DISPUTE_WORKBENCH_ENABLED=false`
- `DISPUTE_WORKBENCH_URL=http://localhost:8092`
- `DISPUTE_WORKBENCH_API_KEY=your-key-here`

Carrier API claim submission is intentionally out of MVP scope. The app generates carrier-ready export packets, but it does not file claims into carrier portals automatically.

## API and UI smoke paths

- `GET /api/health` is unauthenticated application health.
- `GET /api/ready` verifies PostgreSQL and Redis readiness.
- `GET /api/metrics` exposes Prometheus text when metrics are enabled.
- Protected API routes require `X-API-Key`.
- Protected UI routes resolve tenant context from the session.

Useful first API checks after registration:

```bash
curl -H "X-API-Key: <generated-api-key>" http://localhost:8080/api/tenants/me
curl -H "X-API-Key: <generated-api-key>" http://localhost:8080/api/claims
```

## Portfolio criteria

- Adds Java/Spring Boot to the portfolio with a Java 21 / Spring Boot 3.4 Gradle application and production Spring Boot entrypoint.
- Gives the Delivery Gateway its first downstream operational consumer: the `delivery-event-consumer` reads Redis `tracking:events` with consumer group `returns-claims-engine`, turns exception statuses into owned cases, and can backfill through Delivery Gateway REST APIs.
- Connects to four shipped public ecosystem systems: Delivery Gateway, Notification Hub, Workflow Engine, and Dispute Workbench.
- The Foundry story: tracking is not resolution; claims orchestration closes the loop by assigning ownership, deadlines, evidence, exports, actions, and audit history.

## Operating guardrails

- Every tenant-owned table and query is tenant-scoped.
- Delivery Gateway ingestion is optional; manual claim and shipment flows must work standalone.
- Optional Notification Hub, Workflow Engine, and Dispute Workbench connectors must stay disabled unless configured.
- Tracking-event ingestion is idempotent.
- Carrier-specific policy belongs behind `CarrierClaimPolicyRegistry`, not controllers or templates.
