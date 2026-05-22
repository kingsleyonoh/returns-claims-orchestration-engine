# Tenant Context Resolution

## What it establishes

API requests resolve tenant context once from `X-API-Key` and cache it on the servlet request; UI request paths resolve tenant context from the servlet session and reject inactive tenants or users.

## Files

- `src/main/java/com/klevar/claims/tenant/ApiTenantContextResolver.java` — hashes `X-API-Key`, loads active tenant identity, and request-caches `TenantContext`.
- `src/main/java/com/klevar/claims/tenant/SessionTenantContextResolver.java` — loads active tenant/user context from session attributes.
- `src/main/java/com/klevar/claims/tenant/ApiTenantContextInterceptor.java` — MVC interceptor for protected API paths.
- `src/main/java/com/klevar/claims/tenant/SessionTenantContextInterceptor.java` — MVC interceptor for protected UI paths.
- `src/main/java/com/klevar/claims/tenant/TenantWebMvcConfiguration.java` — registers tenant context interceptors.
- `src/test/java/com/klevar/claims/tenant/TenantApiAndContextIntegrationTest.java` — integration coverage for request caching, tenant scoping, inactive session rejection, and tenant API endpoints.

## When to read this

Before writing any code that:

- Adds a protected API endpoint under `/api/**`.
- Adds a protected server-rendered UI route under `/app/**`, `/claims/**`, `/shipments/**`, `/settings/**`, or `/exports/**`.
- Needs the current tenant in a controller, service, or downstream tenant-owned query.
- Rotates or verifies API keys.

## Contract

- API endpoints except self-registration must require `X-API-Key`; use the cached request `TenantContext`, not a second tenant lookup.
- Downstream tenant-owned services must accept or derive tenant identity from `TenantContext` and must not trust request-body tenant IDs.
- API key hashes use `ApiKeyService` with the configured pepper; raw keys are returned only at registration or rotation and are never persisted.
- UI request session context requires both `tenantId` and `userId` session attributes and rejects inactive tenants or users.
- Authentication failures return the shared API error envelope with `AUTHENTICATION_REQUIRED`; inactive tenant/user failures return `TENANT_ACCESS_DENIED`.

## Cross-references

- PRD §2 Architecture Principles — tenant-scoped request resolution.
- PRD §5 Tenant Module — API-key and session tenant resolution.
- PRD §8b Tenant and Auth endpoints.
- `.agent/knowledge/foundation/api-error-handling.md` — shared error envelope.
- `.agent/knowledge/foundation/common-foundation-primitives.md` — `TenantContext` contract.
