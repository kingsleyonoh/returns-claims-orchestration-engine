package com.klevar.claims.integration;

import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

@Service
public class DisputeWorkbenchClient {

    private static final String API_KEY_HEADER = "X-API-Key";

    private final ClaimsRuntimeProperties.DisputeWorkbench properties;
    private final RestClient restClient;

    @Autowired
    public DisputeWorkbenchClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().disputeWorkbench());
    }

    DisputeWorkbenchClient(ClaimsRuntimeProperties.DisputeWorkbench properties) {
        this(properties, EcosystemHttpClientFactory.DEFAULT_CONNECT_TIMEOUT,
                EcosystemHttpClientFactory.DEFAULT_READ_TIMEOUT);
    }

    DisputeWorkbenchClient(ClaimsRuntimeProperties.DisputeWorkbench properties,
            Duration connectTimeout, Duration readTimeout) {
        if (properties == null) {
            throw new IllegalArgumentException("dispute workbench properties are required");
        }
        this.properties = properties;
        this.restClient = EcosystemHttpClientFactory.build(
                properties.url(), API_KEY_HEADER, properties.apiKey(), connectTimeout, readTimeout);
    }

    public ExceptionResponse createException(Map<String, Object> payload) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            throw new IllegalStateException("dispute workbench integration is disabled");
        }
        if (payload == null || payload.isEmpty()) {
            throw new IllegalArgumentException("payload is required");
        }
        try {
            ExceptionResponse response = restClient.post()
                    .uri("/api/exceptions")
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(ExceptionResponse.class);
            return response == null ? new ExceptionResponse(null, null) : response;
        } catch (RestClientException | EcosystemHttpClientFactory.OutboundRedirectBlockedException ex) {
            throw new DisputeWorkbenchException("Dispute Workbench exception creation failed", ex);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record ExceptionResponse(String exceptionId, String id) {
        String resolvedExceptionId() {
            return hasText(exceptionId) ? exceptionId : id;
        }
    }
}
