package com.klevar.claims.shipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.support.ApiIntegrationTestSupport;
import com.klevar.claims.tenant.TenantRegistrationResult;

class ShipmentManualCreateServiceIntegrationTest extends ApiIntegrationTestSupport {

    @jakarta.annotation.Resource
    private ShipmentManualCreateService shipmentManualCreateService;

    @Test
    void manualCreatePersistsShipmentDefaultsAndScopesByTenant() {
        TenantRegistrationResult tenantA = registerTenant("shipment-a");
        TenantRegistrationResult tenantB = registerTenant("shipment-b");
        TenantContext contextA = TenantContext.api(tenantA.tenantId(), tenantA.slug(), tenantA.displayName());
        TenantContext contextB = TenantContext.api(tenantB.tenantId(), tenantB.slug(), tenantB.displayName());

        ShipmentManualCreateService.Shipment shipmentA = shipmentManualCreateService.create(contextA,
                new ShipmentManualCreateService.CreateShipmentCommand(
                        "DHL", "  TRACK-001  ", " ext-001 ", " order-001 ", null,
                        "{\"name\":\"Ada Recipient\"}", "{\"city\":\"Berlin\"}", "{\"source\":\"manual\"}"));
        shipmentManualCreateService.create(contextB, new ShipmentManualCreateService.CreateShipmentCommand(
                "dhl", "TRACK-001", null, "order-other", "in_transit", "{}", "{}", "{}"));

        assertThat(shipmentA.tenantId()).isEqualTo(tenantA.tenantId());
        assertThat(shipmentA.carrier()).isEqualTo("dhl");
        assertThat(shipmentA.trackingNumber()).isEqualTo("TRACK-001");
        assertThat(shipmentA.externalShipmentId()).isEqualTo("ext-001");
        assertThat(shipmentA.orderReference()).isEqualTo("order-001");
        assertThat(shipmentA.currentStatus()).isEqualTo("registered");
        assertThat(shipmentA.recipientSnapshot()).contains("Ada Recipient");
        assertThat(shipmentA.deliveryAddressSnapshot()).contains("Berlin");
        assertThat(shipmentA.metadata()).contains("manual");
        assertThat(countShipments(tenantA.tenantId())).isEqualTo(1);
        assertThat(countShipments(tenantB.tenantId())).isEqualTo(1);
    }

    @Test
    void manualCreateRejectsDuplicateUnsupportedCarrierBadStatusAndBadJson() {
        TenantRegistrationResult tenant = registerTenant("shipment-invalid");
        TenantContext context = TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());

        shipmentManualCreateService.create(context, new ShipmentManualCreateService.CreateShipmentCommand(
                "manual", "TRACK-DUP", null, null, null, "{}", "{}", "{}"));

        assertThatThrownBy(() -> shipmentManualCreateService.create(context,
                new ShipmentManualCreateService.CreateShipmentCommand(
                        "manual", "TRACK-DUP", null, null, null, "{}", "{}", "{}")))
                .isInstanceOf(TenantResourceConflictException.class);
        assertThatThrownBy(() -> shipmentManualCreateService.create(context,
                new ShipmentManualCreateService.CreateShipmentCommand(
                        "royal-mail", "TRACK-2", null, null, null, "{}", "{}", "{}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("carrier");
        assertThatThrownBy(() -> shipmentManualCreateService.create(context,
                new ShipmentManualCreateService.CreateShipmentCommand(
                        "manual", "TRACK-3", null, null, "lost", "{}", "{}", "{}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currentStatus");
        assertThatThrownBy(() -> shipmentManualCreateService.create(context,
                new ShipmentManualCreateService.CreateShipmentCommand(
                        "manual", "TRACK-4", null, null, null, "not-json", "{}", "{}")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("recipientSnapshot");
    }

    private int countShipments(UUID tenantId) {
        return jdbcTemplate.queryForObject("select count(*) from shipments where tenant_id=?", Integer.class, tenantId);
    }
}
