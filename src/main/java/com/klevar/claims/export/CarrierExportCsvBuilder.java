package com.klevar.claims.export;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

@Component
class CarrierExportCsvBuilder {

    String csv(JsonNode snapshot) {
        String header = "claim_number,carrier,tracking_number,case_type,status,priority,currency,estimated_amount,"
                + "refund_amount,reimbursement_amount,claim_summary,classification,evidence_manifest,"
                + "shipment_timeline,tenant_display_name,tenant_contact_email\n";
        JsonNode claim = snapshot.path("claim");
        JsonNode shipment = snapshot.path("shipment");
        JsonNode amounts = snapshot.path("amounts");
        JsonNode tenant = snapshot.path("tenantContact");
        String row = String.join(",",
                cell(claim.path("claimNumber").asText()),
                cell(snapshot.path("carrier").asText()),
                cell(shipment.path("trackingNumber").asText()),
                cell(claim.path("caseType").asText()),
                cell(claim.path("status").asText()),
                cell(claim.path("priority").asText()),
                cell(amounts.path("currency").asText()),
                cell(amounts.path("estimatedAmount").asText()),
                cell(amounts.path("refundAmount").asText()),
                cell(amounts.path("reimbursementAmount").asText()),
                cell(claim.path("summary").asText()),
                cell(json(snapshot.path("classification"))),
                cell(json(snapshot.path("evidenceManifest"))),
                cell(json(shipment.path("timeline"))),
                cell(tenant.path("displayName").asText()),
                cell(tenant.path("contactEmail").asText())) + "\n";
        return header + row;
    }

    private static String json(JsonNode node) {
        return node == null || node.isMissingNode() || node.isNull() ? "" : node.toString();
    }

    private static String cell(String value) {
        String safe = neutralizeFormula(value == null ? "" : value);
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }

    private static String neutralizeFormula(String value) {
        if (value.isEmpty()) {
            return value;
        }
        if ("\t\r\n".indexOf(value.charAt(0)) >= 0) {
            return "'" + value;
        }
        String trimmed = value.stripLeading();
        if (!trimmed.isEmpty() && "=+-@".indexOf(trimmed.charAt(0)) >= 0) {
            return "'" + value;
        }
        return value;
    }
}
