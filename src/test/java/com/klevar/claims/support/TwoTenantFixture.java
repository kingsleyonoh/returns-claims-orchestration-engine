package com.klevar.claims.support;

import java.util.UUID;

public record TwoTenantFixture(TenantFixture tenantA, TenantFixture tenantB) {

    public static TwoTenantFixture distinctTenants() {
        return new TwoTenantFixture(
                new TenantFixture(
                        UUID.fromString("11111111-1111-4111-8111-111111111111"),
                        "tenant-a",
                        "Atlas Returns GmbH"),
                new TenantFixture(
                        UUID.fromString("22222222-2222-4222-8222-222222222222"),
                        "tenant-b",
                        "Björk Claims Oy"));
    }

    public record TenantFixture(UUID id, String slug, String displayName) {
        public String redisKey(String suffix) {
            return "tenant:" + id + ":" + suffix;
        }
    }
}
