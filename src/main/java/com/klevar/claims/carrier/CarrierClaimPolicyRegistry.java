package com.klevar.claims.carrier;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class CarrierClaimPolicyRegistry {

    private final Map<PolicyKey, CarrierClaimPolicy> policies;

    public CarrierClaimPolicyRegistry() {
        this(dhlMvpPolicies());
    }

    private CarrierClaimPolicyRegistry(List<CarrierClaimPolicy> policies) {
        Map<PolicyKey, CarrierClaimPolicy> indexed = new LinkedHashMap<>();
        for (CarrierClaimPolicy policy : policies) {
            indexed.put(new PolicyKey(policy.carrier(), policy.caseType()), policy);
        }
        this.policies = Map.copyOf(indexed);
    }

    public static CarrierClaimPolicyRegistry withMvpPolicies() {
        return new CarrierClaimPolicyRegistry(dhlMvpPolicies());
    }

    public CarrierClaimPolicy register(String carrier, String caseType) {
        String normalizedCarrier = requireNormalized(carrier, "carrier");
        String normalizedCaseType = requireNormalized(caseType, "caseType");
        CarrierClaimPolicy policy = policies.get(new PolicyKey(normalizedCarrier, normalizedCaseType));
        if (policy == null) {
            throw new IllegalArgumentException("Unsupported carrier policy: " + normalizedCarrier + "/" + normalizedCaseType);
        }
        return policy;
    }

    private static List<CarrierClaimPolicy> dhlMvpPolicies() {
        return List.of(
                dhlPolicy("delivery_exception",
                        List.of("tracking_history", "customer_message", "carrier_exception_notice"),
                        "carrier_account_deadline_days",
                        "dhl_delivery_exception_csv",
                        List.of("file_carrier_claim", "escalate_dispute"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_waiting_evidence_over_24h")),
                dhlPolicy("failed_attempt",
                        List.of("tracking_history", "delivery_address", "customer_message"),
                        "carrier_account_deadline_days",
                        "dhl_failed_attempt_csv",
                        List.of("reship", "close_no_action"),
                        List.of("escalate_after_repeated_failed_attempts", "escalate_if_customer_deadline_within_24h")),
                dhlPolicy("return_request",
                        List.of("tracking_history", "invoice", "return_label"),
                        "carrier_account_deadline_days",
                        "dhl_returned_csv",
                        List.of("refund", "file_carrier_claim"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_refund_pending_over_48h")),
                dhlPolicy("incorrect_address",
                        List.of("tracking_history", "delivery_address", "customer_message"),
                        "carrier_account_deadline_days",
                        "dhl_incorrect_address_csv",
                        List.of("reissue_label", "reship"),
                        List.of("escalate_if_address_unconfirmed_over_24h", "escalate_if_customer_deadline_within_24h")),
                dhlPolicy("customer_refund",
                        List.of("tracking_history", "invoice", "customer_message"),
                        "customer_deadline_at",
                        "dhl_customer_refund_csv",
                        List.of("refund", "close_no_action"),
                        List.of("escalate_if_refund_pending_over_48h", "escalate_if_customer_deadline_within_24h")),
                dhlPolicy("carrier_reimbursement",
                        List.of("tracking_history", "invoice", "carrier_response"),
                        "carrier_account_deadline_days",
                        "dhl_carrier_reimbursement_csv",
                        List.of("file_carrier_claim", "escalate_dispute"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_rejected")));
    }

    private static CarrierClaimPolicy dhlPolicy(
            String caseType,
            List<String> requiredEvidenceTypes,
            String claimDeadlineRule,
            String exportTemplate,
            List<String> defaultResolutionActions,
            List<String> autoEscalationRules) {
        return new CarrierClaimPolicy("dhl", caseType, requiredEvidenceTypes, claimDeadlineRule, exportTemplate,
                defaultResolutionActions, autoEscalationRules);
    }

    private static String requireNormalized(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private record PolicyKey(String carrier, String caseType) {
    }
}
