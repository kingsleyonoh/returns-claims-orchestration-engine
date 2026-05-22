package com.klevar.claims.notification;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

public record NotificationHubEventEnvelope(
        @JsonProperty("event_type") String eventType,
        @JsonProperty("event_id") String eventId,
        JsonNode payload) {
}
