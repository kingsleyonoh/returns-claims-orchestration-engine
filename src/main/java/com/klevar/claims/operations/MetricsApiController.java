package com.klevar.claims.operations;

import com.klevar.claims.observability.ObservabilityMetrics;

import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MetricsApiController {

    private final PrometheusMeterRegistry prometheusMeterRegistry;
    private final ObservabilityMetrics observabilityMetrics;

    public MetricsApiController(
            PrometheusMeterRegistry prometheusMeterRegistry,
            ObservabilityMetrics observabilityMetrics) {
        if (prometheusMeterRegistry == null) {
            throw new IllegalArgumentException("prometheusMeterRegistry is required");
        }
        if (observabilityMetrics == null) {
            throw new IllegalArgumentException("observabilityMetrics is required");
        }
        this.prometheusMeterRegistry = prometheusMeterRegistry;
        this.observabilityMetrics = observabilityMetrics;
    }

    @GetMapping(value = "/api/metrics", produces = MediaType.TEXT_PLAIN_VALUE)
    public String metrics() {
        return prometheusMeterRegistry.scrape() + "\n" + observabilityMetrics.supplementalPrometheusScrape();
    }
}
