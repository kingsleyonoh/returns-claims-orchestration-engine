package com.klevar.claims.notification;

import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import com.klevar.claims.claim.ClaimCase;

@Component
public class NotificationHubEventMapper {

    private final ObjectMapper objectMapper;

    public NotificationHubEventMapper(ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("objectMapper is required");
        }
        this.objectMapper = objectMapper;
    }

    public NotificationHubEventEnvelope map(String eventType, ClaimCase claim) {
        if (claim == null) {
            throw new IllegalArgumentException("claim is required");
        }
        String type = requireEventType(eventType);
        return new NotificationHubEventEnvelope(type, eventId(type, claim), payload(claim));
    }

    private String eventId(String eventType, ClaimCase claim) {
        return eventType + ":" + claim.id();
    }

    private JsonNode payload(ClaimCase claim) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("claimId", claim.id().toString());
        values.put("claimNumber", claim.claimNumber());
        values.put("shipmentId", claim.shipmentId() == null ? null : claim.shipmentId().toString());
        values.put("caseType", claim.caseType());
        values.put("status", claim.status());
        values.put("priority", claim.priority());
        values.put("ownerUserId", claim.ownerUserId() == null ? null : claim.ownerUserId().toString());
        values.put("carrierDeadlineAt", claim.carrierDeadlineAt());
        values.put("customerDeadlineAt", claim.customerDeadlineAt());
        values.put("currency", claim.currency());
        values.put("summary", claim.summary());
        values.put("resolutionSummary", claim.resolutionSummary());
        values.put("createdAt", claim.createdAt());
        values.put("updatedAt", claim.updatedAt());
        return objectMapper.valueToTree(values);
    }

    private String requireEventType(String eventType) {
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType is required");
        }
        return eventType.strip();
    }
}
