package com.klevar.claims.common.api;

public class TenantResourceConflictException extends RuntimeException {

    public TenantResourceConflictException(String message) {
        super(message);
    }
}
