package com.klevar.claims.demo;

import java.math.BigDecimal;
import java.util.List;

final class DemoSeedData {

    static final List<CarrierSeed> CARRIERS = List.of(
            new CarrierSeed("dhl", "DHL demo claims", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new CarrierSeed("dpd", "DPD demo claims", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new CarrierSeed("gls", "GLS demo claims", 14,
                    "{\"required\":[\"tracking_history\",\"invoice\",\"customer_message\"]}", "csv"),
            new CarrierSeed("manual", "Manual demo claims", 30,
                    "{\"required\":[\"tracking_history\",\"customer_message\",\"operator_notes\"]}", "json"));

    static final List<ShipmentSeed> SHIPMENTS = List.of(
            new ShipmentSeed("demo-shp-001", "DHL-DEMO-001", "dhl", "ORDER-1001", "delivered"),
            new ShipmentSeed("demo-shp-002", "DPD-DEMO-002", "dpd", "ORDER-1002", "failed_attempt"),
            new ShipmentSeed("demo-shp-003", "GLS-DEMO-003", "gls", "ORDER-1003", "returned"),
            new ShipmentSeed("demo-shp-004", "DHL-DEMO-004", "dhl", "ORDER-1004", "exception"),
            new ShipmentSeed("demo-shp-005", "MANUAL-DEMO-005", "manual", "ORDER-1005", "in_transit"));

    static final List<ClaimCaseSeed> CLAIM_CASES = List.of(
            new ClaimCaseSeed("CLM-DEMO-0001", "DPD-DEMO-002", "failed_attempt", "intake", "medium",
                    "Failed delivery attempt requires customer contact", new BigDecimal("25.00"),
                    "{\"evidenceChecklist\":[\"tracking_history\",\"customer_message\"]}"),
            new ClaimCaseSeed("CLM-DEMO-0002", "GLS-DEMO-003", "return_request", "waiting_evidence", "high",
                    "Returned parcel needs refund/reshipment triage", new BigDecimal("79.99"),
                    "{\"evidenceChecklist\":[\"tracking_history\",\"invoice\",\"customer_message\"]}"),
            new ClaimCaseSeed("CLM-DEMO-0003", "DHL-DEMO-004", "delivery_exception", "in_review", "high",
                    "Carrier exception requires classification before closure", new BigDecimal("149.50"),
                    "{\"evidenceChecklist\":[\"tracking_history\",\"invoice\",\"operator_notes\"]}"));

    private DemoSeedData() {
    }

    record CarrierSeed(String carrier, String displayName, int deadlineDays,
            String evidenceRequirements, String exportFormat) {
    }

    record ShipmentSeed(String externalId, String trackingNumber, String carrier,
            String orderReference, String status) {
    }

    record ClaimCaseSeed(String claimNumber, String trackingNumber, String caseType,
            String status, String priority, String summary, BigDecimal estimatedAmount,
            String classification) {
    }
}
