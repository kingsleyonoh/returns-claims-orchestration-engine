package com.klevar.claims.tenant;

public class TenantAuthorizationException extends RuntimeException {

    public TenantAuthorizationException(String message) {
        super(message);
    }
}
