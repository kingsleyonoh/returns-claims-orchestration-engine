package com.klevar.claims.integration;

import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class DisputeWorkbenchClient {

    private final RestClient restClient;

    @Autowired
    public DisputeWorkbenchClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().disputeWorkbench());
    }

    DisputeWorkbenchClient(ClaimsRuntimeProperties.DisputeWorkbench properties) {
        if (properties == null) {
            throw new IllegalArgumentException("dispute workbench properties are required");
        }
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(new SimpleClientHttpRequestFactory())
                .baseUrl(trimTrailingSlash(properties.url()));
        if (hasText(properties.apiKey())) {
            builder.defaultHeader("X-API-Key", properties.apiKey());
        }
        this.restClient = builder.build();
    }

    public ExceptionResponse createException(Map<String, Object> payload) {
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
        } catch (RestClientException ex) {
            throw new DisputeWorkbenchException("Dispute Workbench exception creation failed", ex);
        }
    }

    private static String trimTrailingSlash(String url) {
        if (!hasText(url)) {
            throw new IllegalArgumentException("dispute workbench url is required");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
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
