package com.klevar.claims.tenant;

public class TenantRegistrationConflictException extends RuntimeException {

    public TenantRegistrationConflictException(String message) {
        super(message);
    }
}
