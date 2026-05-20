package com.klevar.claims.integration;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentEventIngestionService;

@Component
public class DeliveryBackfillJob {

    private static final String LOCK_NAME = "delivery-backfill";
    private static final String SOURCE_NAME = "delivery-backfill";
    private static final String INTEGRATION_NAME = "delivery-gateway";
    private static final int BATCH_SIZE = 50;

    private final ClaimsRuntimeProperties.DeliveryGateway properties;
    private final IntegrationTenantService tenantService;
    private final IngestionCursorRepository cursorRepository;
    private final DeliveryGatewayRestClient restClient;
    private final ShipmentEventIngestionService ingestionService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final JdbcTemplate jdbcTemplate;

    public DeliveryBackfillJob(ClaimsRuntimeProperties runtimeProperties, IntegrationTenantService tenantService,
            IngestionCursorRepository cursorRepository, DeliveryGatewayRestClient restClient,
            ShipmentEventIngestionService ingestionService, DatabaseLockManager lockManager,
            TransactionTemplate transactionTemplate, JdbcTemplate jdbcTemplate) {
        this.properties = runtimeProperties.integrations().deliveryGateway();
        this.tenantService = tenantService;
        this.cursorRepository = cursorRepository;
        this.restClient = restClient;
        this.ingestionService = ingestionService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.jdbcTemplate = jdbcTemplate;
    }

    public int runOnce() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            int count = 0;
            for (TenantContext tenant : tenantService.enabledTenants(INTEGRATION_NAME)) {
                count += backfillTenant(tenant);
            }
            return count;
        });
        return processed == null ? 0 : processed;
    }

    public int runOnce(TenantContext tenant) {
        if (tenant == null) {
            throw new IllegalArgumentException("tenant is required");
        }
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            return tenantService.enabledTenant(tenant.tenantId(), INTEGRATION_NAME)
                    .map(this::backfillTenant)
                    .orElse(0);
        });
        return processed == null ? 0 : processed;
    }

    private int backfillTenant(TenantContext tenant) {
        String lastCursor = cursorRepository.lastMessageId(
                tenant.tenantId(), SOURCE_NAME, properties.consumerGroup()).orElse(null);
        List<String> shipmentIds = shipmentIdsAfterCursor(tenant, lastCursor);
        int processed = 0;
        for (String shipmentId : shipmentIds) {
            DeliveryGatewayRestClient.ShipmentResponse shipment = restClient.getShipment(shipmentId);
            if (shipment == null) {
                throw new IllegalStateException("delivery gateway shipment response is required");
            }
            for (DeliveryGatewayRestClient.ShipmentEventResponse event : restClient.getShipmentEvents(shipmentId)) {
                ingestionService.upsertFromEvent(tenant, toCommand(shipment, event));
            }
            cursorRepository.advance(tenant.tenantId(), SOURCE_NAME, properties.consumerGroup(), shipmentId);
            processed++;
        }
        return processed;
    }

    private List<String> shipmentIdsAfterCursor(TenantContext tenant, String lastCursor) {
        if (lastCursor == null) {
            return jdbcTemplate.queryForList("""
                    select external_shipment_id from shipments
                    where tenant_id = ? and external_shipment_id is not null
                    order by external_shipment_id asc
                    limit ?
                    """, String.class, tenant.tenantId(), BATCH_SIZE);
        }
        return jdbcTemplate.queryForList("""
                select external_shipment_id from shipments
                where tenant_id = ? and external_shipment_id is not null and external_shipment_id > ?
                order by external_shipment_id asc
                limit ?
                """, String.class, tenant.tenantId(), lastCursor, BATCH_SIZE);
    }

    private ShipmentEventIngestionService.UpsertShipmentEventCommand toCommand(
            DeliveryGatewayRestClient.ShipmentResponse shipment,
            DeliveryGatewayRestClient.ShipmentEventResponse event) {
        return new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                firstText(event.carrier(), shipment.carrier()),
                firstText(event.trackingNumber(), shipment.trackingNumber()),
                firstText(event.externalShipmentId(), shipment.externalShipmentId(), shipment.id()),
                firstText(event.orderReference(), shipment.orderReference()),
                event.sourceEventId(), event.status(), event.occurredAt(), json(event.payload()),
                json(firstNode(event.recipientSnapshot(), shipment.recipientSnapshot())),
                json(firstNode(event.deliveryAddressSnapshot(), shipment.deliveryAddressSnapshot())),
                json(firstNode(event.metadata(), shipment.metadata())));
    }

    private JsonNode firstNode(JsonNode first, JsonNode second) {
        return first == null || first.isNull() ? second : first;
    }

    private String firstText(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String json(JsonNode node) {
        return node == null || node.isNull() ? "{}" : node.toString();
    }
}
