package com.klevar.claims.tenant;

public class TenantAuthenticationException extends RuntimeException {

    public TenantAuthenticationException(String message) {
        super(message);
    }
}
