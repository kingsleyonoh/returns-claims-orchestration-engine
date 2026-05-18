package com.klevar.claims.common.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingAuditWriter implements AuditWriter {

    private static final Logger LOGGER = LoggerFactory.getLogger(LoggingAuditWriter.class);

    @Override
    public void write(AuditEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("event is required");
        }
        LOGGER.info(
                "audit_event tenant_id={} actor_type={} entity_type={} entity_id={} action={} created_at={}",
                event.tenantId(),
                event.actor().type(),
                event.entityType(),
                event.entityId(),
                event.action(),
                event.createdAt());
    }
}
