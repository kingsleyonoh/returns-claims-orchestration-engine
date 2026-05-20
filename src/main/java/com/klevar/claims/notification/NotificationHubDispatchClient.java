package com.klevar.claims.notification;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class NotificationHubDispatchClient {

    private final RestClient restClient;

    @Autowired
    public NotificationHubDispatchClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().notificationHub());
    }

    NotificationHubDispatchClient(ClaimsRuntimeProperties.NotificationHub properties) {
        if (properties == null) {
            throw new IllegalArgumentException("notification hub properties are required");
        }
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(new SimpleClientHttpRequestFactory())
                .baseUrl(trimTrailingSlash(properties.url()));
        if (hasText(properties.apiKey())) {
            builder.defaultHeader("X-API-Key", properties.apiKey());
        }
        this.restClient = builder.build();
    }

    public void dispatch(NotificationHubEventEnvelope envelope) {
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

    private static String trimTrailingSlash(String url) {
        if (!hasText(url)) {
            throw new IllegalArgumentException("notification hub url is required");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
