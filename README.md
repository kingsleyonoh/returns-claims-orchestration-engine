# Returns & Claims Orchestration Engine — delivery exceptions become owned claims cases

Built by [Kingsley Onoh](https://kingsleyonoh.com) · Systems Architect

## The Problem

Tracking tells an operations team that a parcel failed, returned, or hit an exception. It does not decide who owns the case, what evidence is missing, when the carrier deadline expires, or how the customer gets resolved.

This system closes that gap: it turns shipment exceptions into tenant-scoped claims with evidence checklists, resolution actions, carrier-ready exports, and an audit trail. The local target is practical, not theoretical: ingest 50 tracking events per second, render a 10,000-case queue in under 1 second, and keep the app useful even when every ecosystem connector is disabled.

## Architecture

```mermaid
%%{init: {'theme':'base','themeVariables':{'primaryColor':'#3B82F6','primaryTextColor':'#F0F0F5','primaryBorderColor':'#3B82F6','lineColor':'#3B82F6','secondaryColor':'#141418','tertiaryColor':'#0D0D0F','background':'#0D0D0F','mainBkg':'#141418','nodeBorder':'#3B82F6','clusterBkg':'#0D0D0F','clusterBorder':'#33333F','titleColor':'#F0F0F5','edgeLabelBackground':'#141418'}}}%%
graph TB
    User[Ops Agent] --> UI[Thymeleaf / HTMX Console]
    User --> API[REST API]

    subgraph Spring[Spring Boot 3.4 App]
        UI --> Claims[Claims + Shipments]
        API --> Claims
        Claims --> Policy[Carrier Policy Registry]
        Claims --> Evidence[Evidence + Export Services]
        Claims --> Jobs[Schedulers + Dispatchers]
        Claims --> Audit[Audit Writer]
    end

    Claims --> PG[(PostgreSQL 16)]
    Jobs --> Redis[(Redis 7 Streams)]
    Evidence --> Files[Local Evidence / Export Storage]

    Delivery[Delivery Gateway] -. optional .-> Redis
    Jobs -. optional .-> Hub[Notification Hub]
    Jobs -. optional .-> Workflow[Workflow Engine]
    Jobs -. optional .-> Disputes[Dispute Workbench]
```

## Key Decisions

- I chose Java 21 and Spring Boot over a lighter Node or Python service because the domain is transactional: tenant isolation, audit trails, scheduled jobs, validation, database migrations, metrics, and integration clients are first-class concerns.
- I chose server-rendered Thymeleaf/HTMX over a separate React app because the product is an operations console, not a consumer-facing portal. The tradeoff is that UI polish needs deliberate CSS work rather than component-library defaults.
- I chose PostgreSQL plus Flyway over an ORM-only schema flow because the system depends on tenant-scoped constraints, idempotency keys, indexes, and auditable migrations.
- I chose optional connectors over required ecosystem dependencies because manual shipment and claim intake must work with no live Delivery Gateway, Notification Hub, Workflow Engine, or Dispute Workbench running.
- I chose carrier export packets over direct carrier submission because the MVP has no reliable carrier sandbox credentials. The app prepares CSV/JSON packets and tracks submission status without pretending to file claims into carrier portals.

## Onboarding

Manual shipment and claim workflows work without optional integrations. Do not enable optional connectors unless you have local or sandbox endpoints and non-production credentials. Carrier API claim submission is intentionally out of MVP scope.

## Setup

### Prerequisites

- Java 21
- Docker Desktop or Docker Engine with Compose
- Node.js 20+ for Playwright and Tailwind tooling
- PostgreSQL 16 and Redis 7 via Docker Compose

### Installation

```bash
git clone https://github.com/kingsleyonoh/returns-claims-orchestration-engine.git
cd returns-claims-orchestration-engine
npm install
```

Gradle uses the checked-in wrapper, so there is no separate JVM dependency install step.

## Environment configuration

Do not commit real secrets. Use `your-key-here` placeholders in `.env.example` and put actual values in `.env.local`, shell variables, or your hosting platform.

### Environment

```bash
cp .env.example .env.local
```

| Variable | Purpose |
|---|---|
| `APP_ENV` | Runtime environment label. |
| `PORT` | Spring Boot HTTP port. |
| `DATABASE_URL` | PostgreSQL JDBC URL. |
| `REDIS_URL` | Redis URL. |
| `SESSION_SECRET` | Server-side session secret. |
| `SELF_REGISTRATION_ENABLED` | Enables tenant registration from UI and API. |
| `DEFAULT_TENANT_TIMEZONE` | Default tenant timezone. |
| `DEFAULT_TENANT_CURRENCY` | Default tenant currency. |
| `LOCAL_STORAGE_PATH` | Evidence and export packet storage root. |
| `API_KEY_PEPPER` | Pepper used when hashing tenant API keys. |
| `ADMIN_BOOTSTRAP_EMAIL` | Optional bootstrap admin identity. |
| `ADMIN_BOOTSTRAP_PASSWORD` | Optional bootstrap admin password. |
| `DELIVERY_GATEWAY_ENABLED` | Enables Delivery Gateway stream/backfill integration. |
| `DELIVERY_GATEWAY_REDIS_URL` | Redis URL for Delivery Gateway stream reads. |
| `DELIVERY_GATEWAY_STREAM` | Redis stream name, normally `tracking:events`. |
| `DELIVERY_GATEWAY_CONSUMER_GROUP` | Redis consumer group for tracking ingestion. |
| `DELIVERY_GATEWAY_API_URL` | Delivery Gateway REST base URL for backfills. |
| `DELIVERY_GATEWAY_API_KEY` | Delivery Gateway API key. |
| `NOTIFICATION_HUB_ENABLED` | Enables outbound claim lifecycle notifications. |
| `NOTIFICATION_HUB_URL` | Notification Hub base URL. |
| `NOTIFICATION_HUB_API_KEY` | Notification Hub API key. |
| `WORKFLOW_ENGINE_ENABLED` | Enables workflow trigger dispatch. |
| `WORKFLOW_ENGINE_URL` | Workflow Engine base URL. |
| `WORKFLOW_ENGINE_API_KEY` | Workflow Engine API key. |
| `WORKFLOW_DEADLINE_ESCALATION_ID` | Workflow route for deadline escalation. |
| `WORKFLOW_RESOLUTION_ACTION_ID` | Workflow route for resolution actions. |
| `DISPUTE_WORKBENCH_ENABLED` | Enables disputed/rejected claim exception creation. |
| `DISPUTE_WORKBENCH_URL` | Dispute Workbench base URL. |
| `DISPUTE_WORKBENCH_API_KEY` | Dispute Workbench API key. |
| `OTEL_EXPORTER_OTLP_ENDPOINT` | OpenTelemetry OTLP endpoint. |
| `OTEL_TRACES_SAMPLER_PROBABILITY` | Trace sampling probability. |
| `LOG_LEVEL` | Root log level. |
| `METRICS_ENABLED` | Prometheus metrics toggle. |

Tracked env files contain placeholders only. Put real secrets in local env files, shell variables, or your hosting platform.

### Run

```bash
docker compose up -d postgres redis
./gradlew bootRun
```

Open:

- UI: `http://localhost:8080/register`
- Health: `http://localhost:8080/api/health`
- Readiness: `http://localhost:8080/api/ready`
- Metrics: `http://localhost:8080/api/metrics`

To run the full local stack in containers:

```bash
docker compose up --build app
```

Optional demo data seed:

```bash
./gradlew seedDemoTenant
```

## How It Works

```text
1. A tenant registers and receives an API key once.
2. An agent creates a manual claim, or a Delivery Gateway event arrives.
3. The system creates or updates the shipment and claim case.
4. Carrier policy decides required evidence, export template, actions, and escalation rules.
5. The agent attaches evidence, queues actions, and generates a CSV/JSON carrier packet.
6. Jobs scan deadlines, build packets, dispatch optional notifications/workflows, and write audit history.
```

## Optional integrations

Delivery Gateway, Notification Hub, Workflow Engine, and Dispute Workbench are implemented as optional connectors and disabled by default. Delivery Gateway uses the `tracking:events` Redis stream with consumer group `returns-claims-engine`.

## Usage

### Fastest demo path: use the web console

1. Start PostgreSQL, Redis, and the app.
2. Open `/register` and create a workspace. Use an IANA timezone such as `Europe/London` and a three-letter currency such as `GBP`.
3. Go to **Claims → New claim**.
4. Enter a manual claim:

   | Field | Example |
   |---|---|
   | Carrier | `manual` |
   | Tracking number | `RCE-DEMO-1001` |
   | Order reference | `ORD-DEMO-1001` |
   | Case type | `delivery_exception` |
   | Priority | `high` |
   | Estimated amount | `149.99` |
   | Customer summary | `Customer reports parcel marked as exception after failed delivery.` |

5. Open the claim detail page.
6. Attach evidence with type `tracking_history`.
7. Queue an action such as `file_carrier_claim` with a unique idempotency key.
8. Generate a `csv` or `json` export.
9. Open **Export Center** and download the carrier packet.

That proves the standalone path: manual shipment and claim creation, queue visibility, evidence, action queueing, export generation, and audit/timeline records.

### Minimal API journey

Register a tenant:

```bash
curl -X POST http://localhost:8080/api/tenants/register \
  -H "Content-Type: application/json" \
  -d '{
    "slug":"demo-ops",
    "displayName":"Demo Ops",
    "legalName":"Demo Ops Ltd",
    "adminEmail":"<admin-email>",
    "adminDisplayName":"Ops Admin",
    "timezone":"Europe/London",
    "defaultCurrency":"GBP"
  }'
```

Response shape:

```json
{
  "tenantId": "uuid",
  "slug": "demo-ops",
  "displayName": "Demo Ops",
  "adminUserEmail": "<admin-email>",
  "apiKey": "shown-once"
}
```

Create a shipment:

```bash
curl -X POST http://localhost:8080/api/shipments \
  -H "Content-Type: application/json" \
  -H "X-API-Key: <generated-api-key>" \
  -d '{
    "carrier":"manual",
    "trackingNumber":"RCE-DEMO-1001",
    "orderReference":"ORD-DEMO-1001",
    "currentStatus":"registered",
    "recipientSnapshot":{},
    "deliveryAddressSnapshot":{},
    "metadata":{}
  }'
```

Create a claim for that shipment:

```bash
curl -X POST http://localhost:8080/api/claims \
  -H "Content-Type: application/json" \
  -H "X-API-Key: <generated-api-key>" \
  -d '{
    "shipmentId":"<shipment-id>",
    "caseType":"delivery_exception",
    "priority":"high",
    "estimatedAmount":149.99,
    "currency":"GBP",
    "summary":"Customer reports parcel marked as exception after failed delivery.",
    "classification":{"source":"manual-demo"}
  }'
```

Claim response shape:

```json
{
  "id": "uuid",
  "shipmentId": "uuid",
  "claimNumber": "CLM-000001",
  "caseType": "delivery_exception",
  "status": "intake",
  "priority": "high",
  "currency": "GBP",
  "summary": "Customer reports parcel marked as exception after failed delivery.",
  "classification": {},
  "createdAt": "timestamp",
  "updatedAt": "timestamp"
}
```

Append an exception event and let the ingestion path dedupe it:

```bash
curl -X POST http://localhost:8080/api/shipments/<shipment-id>/events \
  -H "Content-Type: application/json" \
  -H "X-API-Key: <generated-api-key>" \
  -d '{
    "sourceEventId":"demo-exception-1",
    "status":"exception",
    "occurredAt":"2026-05-22T10:00:00Z",
    "payload":{"note":"manual exception event"},
    "metadata":{}
  }'
```

### What it handles

| Concern | What the system does |
|---|---|
| Tenant isolation | Every tenant-owned table and query is scoped by tenant. |
| Case ownership | Claims have status, owner, priority, deadlines, actions, exports, and audit history. |
| Carrier policy | DHL, DPD, GLS, and manual policies resolve through `CarrierClaimPolicyRegistry`. |
| Evidence | Required evidence checklist and completeness score are derived from carrier/case policy. |
| Exports | CSV and JSON carrier packets include claim, shipment timeline, evidence manifest, amounts, and tenant contact data. |
| Integrations | Connects to four shipped public ecosystem systems: Delivery Gateway, Notification Hub, Workflow Engine, and Dispute Workbench. |
| Operations | Health, readiness, Prometheus metrics, structured logs, and scheduled jobs are included. |

### Endpoint reference

| Surface | Routes |
|---|---|
| Tenant and auth | `POST /api/tenants/register`, `GET /api/tenants/me`, `POST /api/api-keys/rotate` |
| Users | `GET /api/users`, `POST /api/users`, `PATCH /api/users/{id}` |
| Shipments | `GET /api/shipments`, `POST /api/shipments`, `GET /api/shipments/{id}`, `GET/POST /api/shipments/{id}/events` |
| Claims | `GET /api/claims`, `POST /api/claims`, `GET/PATCH /api/claims/{id}`, assign, transition, timeline |
| Evidence | `GET/POST /api/claims/{id}/evidence`, `GET /api/evidence/{id}` |
| Actions and exports | `GET/POST /api/claims/{id}/actions`, `GET/POST /api/claims/{id}/exports`, `GET /api/exports/{id}/download`, `PATCH /api/exports/{id}/status` |
| Integrations | `GET /api/integrations`, `PATCH /api/integrations/{name}`, connection tests, Delivery Gateway backfill |
| Operations | `GET /api/health`, `GET /api/ready`, `GET /api/metrics` |

## Portfolio proof

Adds Java/Spring Boot to the portfolio with a Java 21 / Spring Boot 3.4 backend. It is the first downstream operational consumer of Delivery Gateway `tracking:events`. The Foundry story: tracking is not resolution; claims orchestration closes the loop by assigning ownership, deadlines, evidence, exports, actions, and audit history.

## Testing

```bash
./gradlew test
```

Other useful checks:

```bash
./gradlew check
npm run build:css
npx playwright test
```

Playwright expects a running app unless the specific test config starts one:

```bash
docker compose up -d postgres redis
./gradlew bootRun
npx playwright test
```

## AI Integration

This project includes machine-readable context for AI tools:

| File | What it does |
|------|-------------|
| [`llms.txt`](llms.txt) | Project summary for LLMs ([llmstxt.org](https://llmstxt.org)) |
| [`AGENTS.md`](AGENTS.md) | Full codebase instructions for AI coding agents |
| [`openapi.yaml`](openapi.yaml) | OpenAPI 3.1 API outline |
| [`mcp.json`](mcp.json) | MCP-style API tool catalog for AI IDEs |

### Cursor / Other AI IDEs

Point your AI agent at `AGENTS.md` for full codebase context.

## Deployment

This project ships with a production Compose file for a Spring Boot app, PostgreSQL 16, and Redis 7. No public live URL is configured in this repository.

### Production Stack

| Component | Role |
|---|---|
| `app` | Spring Boot application container from `ghcr.io/kingsleyonoh/returns-claims-orchestration-engine:latest` |
| `postgres` | PostgreSQL 16 database for tenants, claims, evidence metadata, exports, jobs, and audit logs |
| `redis` | Redis 7 for Delivery Gateway stream consumption and job coordination surfaces |

### Self-Host

```bash
docker pull ghcr.io/kingsleyonoh/returns-claims-orchestration-engine:latest
docker compose -f docker-compose.prod.yml up -d
```

Set the environment variables listed in **Setup > Environment** before starting. Keep optional integration flags off until the target ecosystem services and non-production credentials exist.

---

Full case study, architectural breakdown, and engineering deep-dive at [kingsleyonoh.com/projects/returns-claims-orchestration-engine](https://www.kingsleyonoh.com/projects/returns-claims-orchestration-engine)
