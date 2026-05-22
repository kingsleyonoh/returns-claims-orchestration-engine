package com.klevar.claims.carrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class CarrierAccountServiceIntegrationTest extends ApiIntegrationTestSupport {

    @jakarta.annotation.Resource
    private CarrierAccountService carrierAccountService;

    @Test
    void carrierAccountsAreTenantScopedAndSupportCreateListUpdateDelete() {
        TenantRegistrationResult tenantA = registerTenant("carrier-a");
        TenantRegistrationResult tenantB = registerTenant("carrier-b");
        TenantContext contextA = TenantContext.api(tenantA.tenantId(), tenantA.slug(), tenantA.displayName());
        TenantContext contextB = TenantContext.api(tenantB.tenantId(), tenantB.slug(), tenantB.displayName());

        CarrierAccountService.CarrierAccount dhl = carrierAccountService.create(contextA,
                new CarrierAccountService.CreateCarrierAccountCommand(
                        "dhl", "DHL Claims", "https://claims.dhl.example", 21,
                        "{\"pod\":true}", "json", true));
        carrierAccountService.create(contextB, new CarrierAccountService.CreateCarrierAccountCommand(
                "dpd", "DPD Other", null, 14, "{}", "csv", true));

        assertThat(carrierAccountService.list(contextA))
                .extracting(CarrierAccountService.CarrierAccount::displayName)
                .contains("DHL default policy", "DPD default policy", "GLS default policy",
                        "Manual carrier default policy", "DHL Claims")
                .doesNotContain("DPD Other");

        CarrierAccountService.CarrierAccount updated = carrierAccountService.update(contextA, dhl.id(),
                new CarrierAccountService.UpdateCarrierAccountCommand(
                        "DHL Escalations", null, 30, "{\"invoice\":true}", "csv", false));

        assertThat(updated.displayName()).isEqualTo("DHL Escalations");
        assertThat(updated.claimDeadlineDays()).isEqualTo(30);
        assertThat(updated.exportFormat()).isEqualTo("csv");
        assertThat(updated.enabled()).isFalse();
        assertThat(updated.evidenceRequirements()).contains("invoice");

        carrierAccountService.delete(contextA, dhl.id());
        assertThat(carrierAccountService.list(contextA))
                .extracting(CarrierAccountService.CarrierAccount::displayName)
                .containsExactly("DHL default policy", "DPD default policy", "GLS default policy",
                        "Manual carrier default policy");
        assertThat(carrierAccountService.list(contextB)).hasSize(5);
    }

    @Test
    void carrierAccountsRejectInvalidDuplicateAndCrossTenantAccess() {
        TenantRegistrationResult tenantA = registerTenant("carrier-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("carrier-invalid-b");
        TenantContext contextA = TenantContext.api(tenantA.tenantId(), tenantA.slug(), tenantA.displayName());
        TenantContext contextB = TenantContext.api(tenantB.tenantId(), tenantB.slug(), tenantB.displayName());

        assertThatThrownBy(() -> carrierAccountService.create(contextA,
                new CarrierAccountService.CreateCarrierAccountCommand(
                        "royal-mail", "Unsupported", null, 14, "{}", "csv", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("carrier");

        CarrierAccountService.CarrierAccount account = carrierAccountService.create(contextA,
                new CarrierAccountService.CreateCarrierAccountCommand(
                        "manual", "Manual Claims", null, 14, "{}", "csv", true));

        assertThatThrownBy(() -> carrierAccountService.create(contextA,
                new CarrierAccountService.CreateCarrierAccountCommand(
                        "manual", "Manual Claims", null, 14, "{}", "csv", true)))
                .isInstanceOf(TenantResourceConflictException.class);

        assertThatThrownBy(() -> carrierAccountService.update(contextB, account.id(),
                new CarrierAccountService.UpdateCarrierAccountCommand(
                        "Leaked", null, 14, "{}", "csv", true)))
                .isInstanceOf(TenantResourceNotFoundException.class);

        assertThatThrownBy(() -> carrierAccountService.create(contextA,
                new CarrierAccountService.CreateCarrierAccountCommand(
                        "dhl", "Bad JSON", null, 14, "not-json", "csv", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidenceRequirements");
    }
}
