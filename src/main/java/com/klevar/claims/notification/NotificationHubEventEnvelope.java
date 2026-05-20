package com.klevar.claims.notification;

import com.fasterxml.jackson.databind.JsonNode;

public record NotificationHubEventEnvelope(String eventType, String eventId, JsonNode payload) {
}
