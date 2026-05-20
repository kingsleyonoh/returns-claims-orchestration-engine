package com.klevar.claims.carrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class CarrierClaimPolicyRegistryIntegrationTest {

    private final CarrierClaimPolicyRegistry registry = CarrierClaimPolicyRegistry.withMvpPolicies();

    @Test
    void allMvpPolicyCellsResolveThroughRegistryWithRequiredFields() {
        List<PolicyCell> cells = List.of(
                commercialCell("dhl"), commercialCell("dpd"), commercialCell("gls"),
                new PolicyCell("manual", List.of("delivery_exception", "failed_attempt", "return_request",
                        "incorrect_address", "customer_refund", "carrier_reimbursement", "lost_parcel", "damage_claim")));

        for (PolicyCell cell : cells) {
            for (String caseType : cell.caseTypes()) {
                CarrierClaimPolicy policy = registry.register(cell.carrier(), caseType);

                assertThat(policy.carrier()).isEqualTo(cell.carrier());
                assertThat(policy.caseType()).isEqualTo(caseType);
                assertThat(policy.requiredEvidenceTypes()).isNotEmpty();
                assertThat(policy.claimDeadlineRule()).isNotBlank();
                assertThat(policy.exportTemplate()).startsWith(cell.carrier() + "_");
                assertThat(policy.defaultResolutionActions()).isNotEmpty();
                assertThat(policy.autoEscalationRules()).isNotEmpty();
            }
        }
    }

    @Test
    void dhlCarrierReimbursementPolicyRequiresCarrierReadyEvidenceAndAction() {
        CarrierClaimPolicy policy = registry.register("DHL", "carrier_reimbursement");

        assertThat(policy.requiredEvidenceTypes())
                .contains("tracking_history", "invoice", "carrier_response");
        assertThat(policy.defaultResolutionActions()).contains("file_carrier_claim");
        assertThat(policy.exportTemplate()).isEqualTo("dhl_carrier_reimbursement_csv");
    }

    @Test
    void unsupportedDhlLaterCaseTypeIsRejected() {
        assertThatThrownBy(() -> registry.register("dhl", "lost_parcel"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported carrier policy");
    }

    @Test
    void blankCarrierOrCaseTypeIsRejectedBeforePolicyLookup() {
        assertThatThrownBy(() -> registry.register(" ", "delivery_exception"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("carrier is required");
        assertThatThrownBy(() -> registry.register("dhl", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("caseType is required");
    }

    private static PolicyCell commercialCell(String carrier) {
        return new PolicyCell(carrier, List.of("delivery_exception", "failed_attempt", "return_request",
                "incorrect_address", "customer_refund", "carrier_reimbursement"));
    }

    private record PolicyCell(String carrier, List<String> caseTypes) {
    }
}
