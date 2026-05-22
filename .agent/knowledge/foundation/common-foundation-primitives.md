# Common Foundation Primitives

## What it establishes

Shared Java primitives for tenant context, idempotency keys, audit events, PostgreSQL transaction locks, and tenant-scoped local storage paths.

## Files

- `src/main/java/com/klevar/claims/common/tenant/TenantContext.java` — validated tenant identity and request-origin context.
- `src/main/java/com/klevar/claims/common/idempotency/IdempotencyKey.java` — canonical tenant-scoped deduplication key builder.
- `src/main/java/com/klevar/claims/common/audit/AuditEvent.java` — immutable audit event payload with injected-clock timestamps.
- `src/main/java/com/klevar/claims/common/audit/AuditWriter.java` — audit writer seam for later persistence-backed audit logging.
- `src/main/java/com/klevar/claims/common/audit/LoggingAuditWriter.java` — scanned Spring bean that logs audit event metadata without sensitive payloads.
- `src/main/java/com/klevar/claims/common/lock/DatabaseLockManager.java` — job/service lock contract.
- `src/main/java/com/klevar/claims/common/lock/JdbcDatabaseLockManager.java` — PostgreSQL advisory transaction-lock implementation.
- `src/main/java/com/klevar/claims/common/storage/StorageCategory.java` — storage namespaces for evidence and exports.
- `src/main/java/com/klevar/claims/common/storage/StoragePathResolver.java` — tenant-scoped storage path resolver with traversal protection.
- `src/test/java/com/klevar/claims/common/**` — unit and live PostgreSQL tests for the primitive contracts.

## When to read this

Before writing any code that:

- Resolves tenant identity for API, UI, job, or integration paths.
- Builds deduplication keys for tracking events, retries, backfills, or resolution actions.
- Creates audit records or needs to preserve actor/entity/action history.
- Coordinates singleton job work across multiple application containers.
- Reads or writes local evidence/export files under `LOCAL_STORAGE_PATH`.

## Contract

- Tenant-owned work must carry `TenantContext` or an equivalent `tenantId` from it; never run tenant-owned queries without a tenant.
- Idempotency keys must include `tenant_id`, operation, and normalized source key so duplicate detection cannot collide across tenants.
- Time-dependent audit events use an injected `Clock`; do not call system time directly in domain code.
- Database locks are PostgreSQL transaction-scoped advisory locks; acquire them inside the transaction that owns the protected work.
- Local storage paths must be resolved through `StoragePathResolver`; never concatenate file paths from request input.
- `AuditWriter` is the seam that later database-backed audit logging will implement when the `audit_log` migration lands.

## Cross-references

- PRD §2 Architecture Principles.
- PRD §4 `audit_log`, `shipment_events`, `resolution_actions`, and storage-bearing tables.
- PRD §7 Scheduler/Background Jobs.
- `.agent/knowledge/foundation/core-application-bootstrap.md` — injectable clock source.
- `.agent/knowledge/foundation/core-environment-configuration.md` — `LOCAL_STORAGE_PATH` and runtime config source.
