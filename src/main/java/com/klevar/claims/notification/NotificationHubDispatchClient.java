package com.klevar.claims.notification;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

@Service
public class NotificationHubDispatchClient {

    private static final String API_KEY_HEADER = "X-API-Key";

    private final ClaimsRuntimeProperties.NotificationHub properties;
    private final RestClient restClient;

    @Autowired
    public NotificationHubDispatchClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().notificationHub());
    }

    NotificationHubDispatchClient(ClaimsRuntimeProperties.NotificationHub properties) {
        this(properties, EcosystemHttpClientFactory.DEFAULT_CONNECT_TIMEOUT,
                EcosystemHttpClientFactory.DEFAULT_READ_TIMEOUT);
    }

    NotificationHubDispatchClient(ClaimsRuntimeProperties.NotificationHub properties,
            Duration connectTimeout, Duration readTimeout) {
        if (properties == null) {
            throw new IllegalArgumentException("notification hub properties are required");
        }
        this.properties = properties;
        this.restClient = EcosystemHttpClientFactory.build(
                properties.url(), API_KEY_HEADER, properties.apiKey(), connectTimeout, readTimeout);
    }

    public void dispatch(NotificationHubEventEnvelope envelope) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            throw new IllegalStateException("notification hub integration is disabled");
        }
        if (envelope == null) {
            throw new IllegalArgumentException("envelope is required");
        }
        restClient.post()
                .uri("/api/events")
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(envelope)
                .retrieve()
                .toBodilessEntity();
    }
}
