package com.klevar.claims.tenant;

public class TenantRegistrationDisabledException extends RuntimeException {

    public TenantRegistrationDisabledException() {
        super("Tenant self-registration is disabled");
    }
}
