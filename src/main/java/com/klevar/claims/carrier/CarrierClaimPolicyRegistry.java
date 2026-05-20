package com.klevar.claims.carrier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

@Component
public class CarrierClaimPolicyRegistry {

    private static final List<String> COMMERCIAL_CARRIERS = List.of("dhl", "dpd", "gls");
    private final Map<PolicyKey, CarrierClaimPolicy> policies;

    public CarrierClaimPolicyRegistry() {
        this(mvpPolicies());
    }

    private CarrierClaimPolicyRegistry(List<CarrierClaimPolicy> policies) {
        Map<PolicyKey, CarrierClaimPolicy> indexed = new LinkedHashMap<>();
        for (CarrierClaimPolicy policy : policies) {
            indexed.put(new PolicyKey(policy.carrier(), policy.caseType()), policy);
        }
        this.policies = Map.copyOf(indexed);
    }

    public static CarrierClaimPolicyRegistry withMvpPolicies() {
        return new CarrierClaimPolicyRegistry(mvpPolicies());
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

    private static List<CarrierClaimPolicy> mvpPolicies() {
        List<CarrierClaimPolicy> values = new ArrayList<>();
        for (String carrier : COMMERCIAL_CARRIERS) {
            commercialDefinitions().forEach(definition -> values.add(policy(carrier, definition)));
        }
        manualDefinitions().forEach(definition -> values.add(policy("manual", definition)));
        return List.copyOf(values);
    }

    private static List<PolicyDefinition> commercialDefinitions() {
        return List.of(
                definition("delivery_exception", List.of("tracking_history", "customer_message", "carrier_exception_notice"),
                        "carrier_account_deadline_days", List.of("file_carrier_claim", "escalate_dispute"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_waiting_evidence_over_24h")),
                definition("failed_attempt", List.of("tracking_history", "delivery_address", "customer_message"),
                        "carrier_account_deadline_days", List.of("reship", "close_no_action"),
                        List.of("escalate_after_repeated_failed_attempts", "escalate_if_customer_deadline_within_24h")),
                definition("return_request", List.of("tracking_history", "invoice", "return_label"),
                        "carrier_account_deadline_days", List.of("refund", "file_carrier_claim"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_refund_pending_over_48h")),
                definition("incorrect_address", List.of("tracking_history", "delivery_address", "customer_message"),
                        "carrier_account_deadline_days", List.of("reissue_label", "reship"),
                        List.of("escalate_if_address_unconfirmed_over_24h", "escalate_if_customer_deadline_within_24h")),
                definition("customer_refund", List.of("tracking_history", "invoice", "customer_message"),
                        "customer_deadline_at", List.of("refund", "close_no_action"),
                        List.of("escalate_if_refund_pending_over_48h", "escalate_if_customer_deadline_within_24h")),
                definition("carrier_reimbursement", List.of("tracking_history", "invoice", "carrier_response"),
                        "carrier_account_deadline_days", List.of("file_carrier_claim", "escalate_dispute"),
                        List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_rejected")));
    }

    private static List<PolicyDefinition> manualDefinitions() {
        List<PolicyDefinition> definitions = new ArrayList<>(commercialDefinitions());
        definitions.add(definition("lost_parcel", List.of("tracking_history", "invoice", "customer_message"),
                "carrier_account_deadline_days", List.of("refund", "reship", "file_carrier_claim"),
                List.of("escalate_if_carrier_deadline_within_48h", "escalate_if_customer_deadline_within_24h")));
        definitions.add(definition("damage_claim", List.of("tracking_history", "invoice", "damage_photos"),
                "carrier_account_deadline_days", List.of("refund", "file_carrier_claim", "escalate_dispute"),
                List.of("escalate_if_waiting_evidence_over_24h", "escalate_if_rejected")));
        return List.copyOf(definitions);
    }

    private static PolicyDefinition definition(String caseType, List<String> evidence, String deadlineRule,
            List<String> actions, List<String> escalations) {
        return new PolicyDefinition(caseType, evidence, deadlineRule, actions, escalations);
    }

    private static CarrierClaimPolicy policy(String carrier, PolicyDefinition definition) {
        return new CarrierClaimPolicy(carrier, definition.caseType(), definition.requiredEvidenceTypes(),
                definition.claimDeadlineRule(), carrier + "_" + exportSlug(definition.caseType()) + "_csv",
                definition.defaultResolutionActions(), definition.autoEscalationRules());
    }

    private static String exportSlug(String caseType) {
        return "return_request".equals(caseType) ? "returned" : caseType;
    }

    private static String requireNormalized(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    private record PolicyDefinition(String caseType, List<String> requiredEvidenceTypes, String claimDeadlineRule,
            List<String> defaultResolutionActions, List<String> autoEscalationRules) {
    }

    private record PolicyKey(String carrier, String caseType) {
    }
}
