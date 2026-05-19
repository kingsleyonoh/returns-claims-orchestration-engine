package com.klevar.claims.common.api;

public class TenantResourceNotFoundException extends RuntimeException {

    public TenantResourceNotFoundException(String message) {
        super(message);
    }
}
