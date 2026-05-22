package com.klevar.claims.common.audit;

public interface AuditWriter {
    void write(AuditEvent event);
}
