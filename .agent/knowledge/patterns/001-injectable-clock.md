# Injectable Clock

## Purpose

Keep time-dependent domain behavior deterministic by injecting `java.time.Clock` instead of calling system time directly.

## When to use

- Services that calculate deadlines, audit timestamps, retry windows, idempotency expiry, or SLA windows.
- Tests that need stable current time without sleeping or patching static time APIs.
- Any module where wrong current-time handling could make a case deadline or audit record nondeterministic.

## How it works

- Production uses the shared `Clock` bean from `ApplicationClockConfiguration`.
- Domain and application services accept `Clock` through constructor injection.
- Tests provide a fixed `Clock` bean or instantiate services with `Clock.fixed(...)`.
- The production bean remains `@ConditionalOnMissingBean` so tests and specialized configurations can override it cleanly.

## Example

```java
@Service
class DeadlineService {
    private final Clock clock;

    DeadlineService(Clock clock) {
        this.clock = clock;
    }

    Instant deadlineFromNow(Duration window) {
        return Instant.now(clock).plus(window);
    }
}
```

## Cross-references

- Originating batch: Batch 2 — Spring Boot startup/DI setup.
- Sibling foundation primitive: `.agent/knowledge/foundation/core-application-bootstrap.md`.
