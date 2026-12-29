package com.klevar.claims.common.http;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.Duration;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

public final class EcosystemHttpClientFactory {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(3);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(10);
    public static final String DEFAULT_API_KEY_HEADER = "X-API-Key";

    private EcosystemHttpClientFactory() {
    }

    public static RestClient build(String baseUrl, String apiKey) {
        return build(baseUrl, DEFAULT_API_KEY_HEADER, apiKey, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT);
    }

    public static RestClient build(String baseUrl, String apiKey, Duration connectTimeout, Duration readTimeout) {
        return build(baseUrl, DEFAULT_API_KEY_HEADER, apiKey, connectTimeout, readTimeout);
    }

    public static RestClient build(
            String baseUrl,
            String apiKeyHeader,
            String apiKey,
            Duration connectTimeout,
            Duration readTimeout) {
        String normalizedBaseUrl = validateAndTrimBaseUrl(baseUrl);
        Duration effectiveConnect = requirePositiveDuration(connectTimeout, "connectTimeout");
        Duration effectiveRead = requirePositiveDuration(readTimeout, "readTimeout");
        String effectiveHeader = hasText(apiKeyHeader) ? apiKeyHeader.strip() : DEFAULT_API_KEY_HEADER;

        NoRedirectClientHttpRequestFactory requestFactory = new NoRedirectClientHttpRequestFactory();
        requestFactory.setConnectTimeout(effectiveConnect);
        requestFactory.setReadTimeout(effectiveRead);

        RestClient.Builder builder = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(normalizedBaseUrl)
                .defaultStatusHandler(HttpStatusCode::is3xxRedirection, (request, response) -> {
                    throw new OutboundRedirectBlockedException(
                            "Outbound HTTP redirects are disabled (HTTP " + response.getStatusCode().value() + ")");
                });
        if (hasText(apiKey)) {
            builder.defaultHeader(effectiveHeader, apiKey);
        }
        return builder.build();
    }

    private static String validateAndTrimBaseUrl(String url) {
        if (!hasText(url)) {
            throw new IllegalArgumentException("integration base URL is required");
        }
        String trimmed = url.strip();
        if (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        URI uri = URI.create(trimmed);
        String scheme = uri.getScheme();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) || !hasText(uri.getHost())) {
            throw new IllegalArgumentException("integration base URL must be an http:// or https:// URL");
        }
        return trimmed;
    }

    private static Duration requirePositiveDuration(Duration duration, String name) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    static final class NoRedirectClientHttpRequestFactory extends SimpleClientHttpRequestFactory {

        @Override
        protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
            super.prepareConnection(connection, httpMethod);
            connection.setInstanceFollowRedirects(false);
        }
    }

    public static final class OutboundRedirectBlockedException extends IllegalStateException {

        public OutboundRedirectBlockedException(String message) {
            super(message);
        }
    }
}
