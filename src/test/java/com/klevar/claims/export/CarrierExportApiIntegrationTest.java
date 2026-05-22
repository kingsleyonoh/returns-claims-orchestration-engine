package com.klevar.claims.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class CarrierExportApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void generatesCarrierCsvExportWithSnapshotDataForTenant() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carrier-export-a");
        UUID claimId = createClaimWithEvidenceAndTimeline(tenant.apiKey(), "EXP-A-1");

        String response = mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"csv"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.carrier").value("dhl"))
                .andExpect(jsonPath("$.format").value("csv"))
                .andExpect(jsonPath("$.status").value("generated"))
                .andExpect(jsonPath("$.payloadSnapshot.claim.claimNumber").isNotEmpty())
                .andExpect(jsonPath("$.payloadSnapshot.shipment.timeline.length()").value(1))
                .andExpect(jsonPath("$.payloadSnapshot.classification.reason").value("returned damaged"))
                .andExpect(jsonPath("$.payloadSnapshot.evidenceManifest.length()").value(1))
                .andExpect(jsonPath("$.payloadSnapshot.amounts.refundAmount").value(12.34))
                .andExpect(jsonPath("$.payloadSnapshot.tenantContact.displayName").value("Sample carrier-export-a"))
                .andExpect(jsonPath("$.payloadSnapshot.tenantContact.contactEmail").value("admin@carrier-export-a.example"))
                .andExpect(jsonPath("$.filePath").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        JsonNode export = objectMapper.readTree(response);
        Path csvPath = exportPath(tenant.tenantId(), UUID.fromString(export.get("id").asText()));
        assertThat(Files.exists(csvPath)).isTrue();
        String csv = Files.readString(csvPath);
        assertThat(csv).contains("claim_number,carrier,tracking_number,case_type,status,priority,currency")
                .contains("claim_summary,classification,evidence_manifest,shipment_timeline");
        assertThat(csv).contains("dhl").contains("EXP-A-1").contains("Sample carrier-export-a")
                .contains("admin@carrier-export-a.example").contains("Generate export")
                .contains("returned damaged").contains("tracking_history").contains("Carrier tracking export")
                .contains("2026-05-19T10:15:30Z").contains("return hub");

        mockMvc.perform(get("/api/claims/{id}/exports", claimId).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimId").value(claimId.toString()))
                .andExpect(jsonPath("$.exports.length()").value(1));
    }

    @Test
    void generatesCarrierJsonExportWithSnapshotDataForTenant() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carrier-export-json");
        UUID claimId = createClaimWithEvidenceAndTimeline(tenant.apiKey(), "EXP-JSON-1");

        String response = mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"json"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.format").value("json"))
                .andExpect(jsonPath("$.status").value("generated"))
                .andExpect(jsonPath("$.payloadSnapshot.claim.claimNumber").isNotEmpty())
                .andExpect(jsonPath("$.payloadSnapshot.shipment.timeline.length()").value(1))
                .andExpect(jsonPath("$.payloadSnapshot.evidenceManifest[0].evidenceType").value("tracking_history"))
                .andExpect(jsonPath("$.payloadSnapshot.tenantContact.contactEmail")
                        .value("admin@carrier-export-json.example"))
                .andReturn().getResponse().getContentAsString();

        JsonNode export = objectMapper.readTree(response);
        JsonNode jsonFile = objectMapper.readTree(Files.readString(
                exportPath(tenant.tenantId(), UUID.fromString(export.get("id").asText()))));
        assertThat(jsonFile.path("claim").path("summary").asText()).isEqualTo("Generate export");
        assertThat(jsonFile.path("shipment").path("trackingNumber").asText()).isEqualTo("EXP-JSON-1");
        assertThat(jsonFile.path("tenantContact").path("displayName").asText())
                .isEqualTo("Sample carrier-export-json");
    }

    @Test
    void recordsFailedCarrierExportWhenPacketCannotBeWritten() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carrier-export-failure");
        UUID claimId = createClaimWithEvidenceAndTimeline(tenant.apiKey(), "EXP-FAIL-1");
        Path exportsDirectory = Path.of("./var/storage").toAbsolutePath().normalize()
                .resolve("tenants")
                .resolve(tenant.tenantId().toString())
                .resolve("exports");
        Files.createDirectories(exportsDirectory.getParent());
        Files.writeString(exportsDirectory, "not a directory");

        String response = mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"json"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.format").value("json"))
                .andExpect(jsonPath("$.status").value("failed"))
                .andExpect(jsonPath("$.failureReason").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        JsonNode export = objectMapper.readTree(response);
        String storedStatus = jdbcTemplate.queryForObject(
                "select status from carrier_exports where tenant_id=? and id=?", String.class,
                tenant.tenantId(), UUID.fromString(export.get("id").asText()));
        String failureReason = jdbcTemplate.queryForObject(
                "select failure_reason from carrier_exports where tenant_id=? and id=?", String.class,
                tenant.tenantId(), UUID.fromString(export.get("id").asText()));
        assertThat(storedStatus).isEqualTo("failed");
        assertThat(failureReason).contains("export packet");
        Files.deleteIfExists(exportsDirectory);
    }

    @Test
    void carrierCsvNeutralizesSpreadsheetFormulaCells() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carrier-export-formula");
        UUID claimId = createClaimWithEvidenceAndTimeline(tenant.apiKey(), "=EXP-FORMULA", "+SUM(1,1)");

        String response = mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"csv"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.filePath").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        JsonNode export = objectMapper.readTree(response);
        String csv = Files.readString(exportPath(tenant.tenantId(), UUID.fromString(export.get("id").asText())));
        assertThat(csv).contains("'=EXP-FORMULA").contains("\"'+SUM(1,1)\"");
    }

    @Test
    void downloadsGeneratedExportAndUpdatesSubmissionStatusForTenant() throws Exception {
        TenantRegistrationResult tenant = registerTenant("carrier-export-download");
        UUID claimId = createClaimWithEvidenceAndTimeline(tenant.apiKey(), "EXP-DOWNLOAD-1");
        String exportBody = mockMvc.perform(post("/api/claims/{id}/exports", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"csv"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID exportId = UUID.fromString(objectMapper.readTree(exportBody).get("id").asText());

        mockMvc.perform(get("/api/exports/{id}/download", exportId).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString(exportId + ".csv")))
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(containsString("Generate export")))
                .andExpect(content().string(containsString("EXP-DOWNLOAD-1")));

        mockMvc.perform(patch("/api/exports/{id}/status", exportId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"submitted"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("submitted"))
                .andExpect(jsonPath("$.submittedAt").isNotEmpty())
                .andExpect(jsonPath("$.failureReason").doesNotExist());

        mockMvc.perform(get("/api/claims/{id}/exports", claimId).header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exports[0].status").value("submitted"))
                .andExpect(jsonPath("$.exports[0].submittedAt").isNotEmpty());

        mockMvc.perform(patch("/api/exports/{id}/status", exportId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"failed","failureReason":"Carrier portal rejected the packet"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("failed"))
                .andExpect(jsonPath("$.failureReason").value("Carrier portal rejected the packet"));
    }

    @Test
    void rejectsInvalidExportStatusAndCrossTenantDownload() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("carrier-export-status-a");
        TenantRegistrationResult tenantB = registerTenant("carrier-export-status-b");
        UUID claimA = createClaimWithEvidenceAndTimeline(tenantA.apiKey(), "EXP-STATUS-A");
        String exportBody = mockMvc.perform(post("/api/claims/{id}/exports", claimA)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"json"}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID exportId = UUID.fromString(objectMapper.readTree(exportBody).get("id").asText());

        mockMvc.perform(get("/api/exports/{id}/download", exportId).header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        mockMvc.perform(patch("/api/exports/{id}/status", exportId)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"queued"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(patch("/api/exports/{id}/status", exportId)
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"submitted"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/api/exports/{id}/download", exportId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void rejectsUnsupportedAndCrossTenantCarrierExports() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("carrier-export-invalid-a");
        TenantRegistrationResult tenantB = registerTenant("carrier-export-invalid-b");
        UUID claimA = createClaimWithEvidenceAndTimeline(tenantA.apiKey(), "EXP-A-X");
        UUID claimB = createClaimWithEvidenceAndTimeline(tenantB.apiKey(), "EXP-B-X");

        mockMvc.perform(post("/api/claims/{id}/exports", claimA)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"pdf"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/claims/{id}/exports", claimB)
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"format":"csv"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/api/claims/{id}/exports", claimA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
    }

    private Path exportPath(UUID tenantId, UUID exportId) {
        String path = jdbcTemplate.queryForObject(
                "select file_path from carrier_exports where tenant_id=? and id=?", String.class, tenantId, exportId);
        return Path.of(path);
    }

    private UUID createClaimWithEvidenceAndTimeline(String apiKey, String trackingNumber) throws Exception {
        return createClaimWithEvidenceAndTimeline(apiKey, trackingNumber, "Generate export");
    }

    private UUID createClaimWithEvidenceAndTimeline(String apiKey, String trackingNumber, String summary) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"returned","orderReference":"ORDER-%s"}
                                """.formatted(trackingNumber, trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        mockMvc.perform(post("/api/shipments/{id}/events", shipmentId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sourceEventId":"%s-event","status":"returned","occurredAt":"2026-05-19T10:15:30Z","payload":{"scan":"return hub"}}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated());
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "shipmentId":"%s",
                                  "caseType":"return_request",
                                  "summary":"%s",
                                  "refundAmount":12.34,
                                  "estimatedAmount":15.00,
                                  "reimbursementAmount":9.99,
                                  "classification":{"reason":"returned damaged"}
                                }
                                """.formatted(shipmentId, summary)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID claimId = UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
        mockMvc.perform(post("/api/claims/{id}/evidence", claimId)
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"evidenceType":"tracking_history","title":"Carrier tracking export"}
                                """))
                .andExpect(status().isCreated());
        return claimId;
    }
}
