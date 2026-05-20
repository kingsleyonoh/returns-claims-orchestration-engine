package com.klevar.claims.integration;

import java.time.Instant;

public record DeliveryGatewayTrackingEvent(
        String messageId,
        String tenantId,
        String sourceEventId,
        String carrier,
        String trackingNumber,
        String externalShipmentId,
        String orderReference,
        String status,
        Instant occurredAt,
        String payload,
        String recipientSnapshot,
        String deliveryAddressSnapshot,
        String metadata) {
}
