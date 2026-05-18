package com.klevar.claims.common.audit;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEvent(
        UUID tenantId,
        Actor actor,
        String entityType,
        UUID entityId,
        String action,
        Map<String, Object> beforeState,
        Map<String, Object> afterState,
        Instant createdAt) {

    public AuditEvent {
        require(tenantId != null, "tenantId is required");
        require(actor != null, "actor is required");
        require(hasText(entityType), "entityType is required");
        require(entityId != null, "entityId is required");
        require(hasText(action), "action is required");
        entityType = entityType.strip();
        action = action.strip();
        beforeState = beforeState == null ? Map.of() : Map.copyOf(beforeState);
        afterState = afterState == null ? Map.of() : Map.copyOf(afterState);
        require(createdAt != null, "createdAt is required");
    }

    public static AuditEvent record(
            UUID tenantId,
            Actor actor,
            String entityType,
            UUID entityId,
            String action,
            Map<String, Object> beforeState,
            Map<String, Object> afterState,
            Clock clock) {
        require(clock != null, "clock is required");
        return new AuditEvent(
                tenantId,
                actor,
                entityType,
                entityId,
                action,
                beforeState,
                afterState,
                Instant.now(clock));
    }

    public record Actor(String type, String id) {
        public Actor {
            require(hasText(type), "actor type is required");
            id = hasText(id) ? id.strip() : null;
            type = type.strip();
        }

        public static Actor apiKey(String id) {
            return new Actor("api_key", id);
        }

        public static Actor user(String id) {
            return new Actor("user", id);
        }

        public static Actor system() {
            return new Actor("system", null);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
