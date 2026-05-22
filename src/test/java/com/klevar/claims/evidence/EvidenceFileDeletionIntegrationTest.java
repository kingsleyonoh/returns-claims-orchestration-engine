package com.klevar.claims.evidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class EvidenceFileDeletionIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StoragePathResolver pathResolver;

    @Test
    void deletingFileBackedEvidenceRemovesTenantStorageObject() throws Exception {
        TenantRegistrationResult tenant = registerTenant("evidence-delete-file");
        UUID claimId = createClaim(tenant.apiKey(), "DHL-EVID-FILE-DELETE");
        String encoded = Base64.getEncoder().encodeToString("delete me".getBytes(StandardCharsets.UTF_8));

        String createdBody = mockMvc.perform(post("/api/claims/{id}/evidence", claimId)
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "evidenceType":"customer_message",
                                  "title":"Delete file too",
                                  "fileName":"delete-me.txt",
                                  "contentType":"text/plain",
                                  "contentBase64":"%s"
                                }
                                """.formatted(encoded)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        JsonNode created = objectMapper.readTree(createdBody);
        Path storedPath = storagePath(tenant.tenantId(), created.get("storageRef").asText());
        assertThat(storedPath).exists();

        mockMvc.perform(delete("/api/evidence/{id}", created.get("id").asText())
                        .header("X-API-Key", tenant.apiKey()))
                .andExpect(status().isNoContent());

        assertThat(storedPath).doesNotExist();
    }

    private Path storagePath(UUID tenantId, String storageRef) {
        String prefix = "local://evidence/";
        assertThat(storageRef).startsWith(prefix);
        return pathResolver.resolveTenantPath(tenantId, StorageCategory.EVIDENCE, storageRef.substring(prefix.length()));
    }

    private UUID createClaim(String apiKey, String trackingNumber) throws Exception {
        String shipmentBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"%s","currentStatus":"exception"}
                                """.formatted(trackingNumber)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String shipmentId = objectMapper.readTree(shipmentBody).get("id").asText();
        String claimBody = mockMvc.perform(post("/api/claims")
                        .header("X-API-Key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"shipmentId":"%s","caseType":"delivery_exception","summary":"Delete evidence bytes"}
                                """.formatted(shipmentId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(objectMapper.readTree(claimBody).get("id").asText());
    }
}
