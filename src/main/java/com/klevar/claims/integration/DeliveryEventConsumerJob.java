package com.klevar.claims.integration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.shipment.ShipmentEventIngestionService;

@Component
public class DeliveryEventConsumerJob {

    private static final String LOCK_NAME = "delivery-event-consumer";
    private static final String INTEGRATION_NAME = "delivery-gateway";
    private static final int BATCH_SIZE = 50;

    private final ClaimsRuntimeProperties.DeliveryGateway properties;
    private final DeliveryGatewayRedisStreamClient streamClient;
    private final ShipmentEventIngestionService ingestionService;
    private final IntegrationTenantService tenantService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;

    public DeliveryEventConsumerJob(ClaimsRuntimeProperties runtimeProperties,
            DeliveryGatewayRedisStreamClient streamClient,
            ShipmentEventIngestionService ingestionService,
            IntegrationTenantService tenantService,
            DatabaseLockManager lockManager,
            TransactionTemplate transactionTemplate) {
        this.properties = runtimeProperties.integrations().deliveryGateway();
        this.streamClient = streamClient;
        this.ingestionService = ingestionService;
        this.tenantService = tenantService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
    }

    public int pollOnce() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        List<String> processedMessageIds = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return List.of();
            }
            streamClient.ensureConsumerGroup();
            String consumer = consumerName();
            List<DeliveryGatewayTrackingEvent> events = streamClient.readPendingEvents(
                    consumer, BATCH_SIZE, Duration.ZERO);
            if (events.isEmpty()) {
                events = streamClient.readNewEvents(consumer, BATCH_SIZE, Duration.ofMillis(250));
            }
            List<String> messageIds = new ArrayList<>();
            Map<UUID, TenantContext> tenantsById = new HashMap<>();
            for (DeliveryGatewayTrackingEvent event : events) {
                process(event, tenantsById);
                messageIds.add(event.messageId());
            }
            return messageIds;
        });
        if (processedMessageIds == null || processedMessageIds.isEmpty()) {
            return 0;
        }
        streamClient.acknowledgeAll(processedMessageIds);
        return processedMessageIds.size();
    }

    private void process(DeliveryGatewayTrackingEvent event, Map<UUID, TenantContext> tenantsById) {
        UUID tenantId = parseTenantId(event.tenantId());
        TenantContext tenant = tenantsById.computeIfAbsent(tenantId, id -> tenantService.enabledTenant(id, INTEGRATION_NAME)
                .orElseThrow(() -> new IllegalArgumentException("delivery gateway tenant is not enabled")));
        ingestionService.upsertFromEvent(tenant, new ShipmentEventIngestionService.UpsertShipmentEventCommand(
                event.carrier(), event.trackingNumber(), event.externalShipmentId(), event.orderReference(),
                event.sourceEventId(), event.status(), event.occurredAt(), event.payload(),
                event.recipientSnapshot(), event.deliveryAddressSnapshot(), event.metadata()));
    }

    private UUID parseTenantId(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("tenantId is required on delivery gateway event");
        }
        try {
            return UUID.fromString(value.strip());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("tenantId must be a UUID", ex);
        }
    }

    private String consumerName() {
        return "returns-claims-engine-" + ProcessHandle.current().pid();
    }
}
