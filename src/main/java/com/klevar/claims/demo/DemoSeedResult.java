package com.klevar.claims.demo;

import java.util.UUID;

public record DemoSeedResult(
        UUID tenantId,
        UUID adminUserId,
        boolean tenantCreated,
        int carrierAccountsSeeded,
        int shipmentsSeeded,
        int claimCasesSeeded,
        boolean futureTablesAvailable) {
}
