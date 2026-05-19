package com.klevar.claims.shipment;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ShipmentApiIntegrationTest extends ApiIntegrationTestSupport {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shipmentsApiCreatesListsAndFetchesOnlyCurrentTenantShipments() throws Exception {
        TenantRegistrationResult tenantA = registerTenant("shipments-api-a");
        TenantRegistrationResult tenantB = registerTenant("shipments-api-b");

        String createdBody = mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenantA.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "carrier": "DHL",
                                  "trackingNumber": " API-TRACK-1 ",
                                  "externalShipmentId": " ext-api-1 ",
                                  "orderReference": " order-api-1 ",
                                  "currentStatus": "in_transit",
                                  "recipientSnapshot": {"name":"Ada API"},
                                  "deliveryAddressSnapshot": {"city":"Berlin"},
                                  "metadata": {"source":"api"}
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.carrier").value("dhl"))
                .andExpect(jsonPath("$.trackingNumber").value("API-TRACK-1"))
                .andExpect(jsonPath("$.currentStatus").value("in_transit"))
                .andExpect(jsonPath("$.recipientSnapshot.name").value("Ada API"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String createdId = objectMapper.readTree(createdBody).get("id").asText();

        mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenantB.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"dhl","trackingNumber":"API-TRACK-1"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/shipments").header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shipments.length()").value(1))
                .andExpect(jsonPath("$.shipments[0].id").value(createdId))
                .andExpect(jsonPath("$.shipments[0].trackingNumber").value("API-TRACK-1"));

        mockMvc.perform(get("/api/shipments/{id}", createdId).header("X-API-Key", tenantA.apiKey()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(createdId))
                .andExpect(jsonPath("$.metadata.source").value("api"));

        mockMvc.perform(get("/api/shipments/{id}", createdId).header("X-API-Key", tenantB.apiKey()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_NOT_FOUND"));
    }

    @Test
    void shipmentsApiRejectsUnauthenticatedInvalidAndDuplicateRequests() throws Exception {
        TenantRegistrationResult tenant = registerTenant("shipments-api-invalid");

        mockMvc.perform(get("/api/shipments"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"royal-mail","trackingNumber":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"manual","trackingNumber":"DUP-TRACK"}
                                """))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/shipments")
                        .header("X-API-Key", tenant.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"carrier":"manual","trackingNumber":"DUP-TRACK"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TENANT_RESOURCE_CONFLICT"));
    }
}
