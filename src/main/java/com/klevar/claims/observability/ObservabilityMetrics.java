package com.klevar.claims.observability;

import java.util.concurrent.atomic.AtomicLong;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class ObservabilityMetrics {

    private static final String UNKNOWN = "unknown";

    private final MeterRegistry registry;
    private final AtomicLong claimCreatedTotal = new AtomicLong();

    public ObservabilityMetrics(MeterRegistry registry) {
        if (registry == null) {
            throw new IllegalArgumentException("registry is required");
        }
        this.registry = registry;
        registerCounterFamilies();
    }

    public void recordClaimCreated(String caseType) {
        claimCreatedTotal.incrementAndGet();
    }

    public void recordTrackingEventIngested(String carrier, String status) {
        registry.counter("tracking.events.ingested", "carrier", tag(carrier), "status", tag(status)).increment();
    }

    public void recordTrackingEventDuplicate(String carrier) {
        increment("tracking.events.deduped", "carrier", tag(carrier));
    }

    public void recordDeadlineBreach(String deadlineType) {
        increment("case.deadline.breaches", "deadline_type", tag(deadlineType));
    }

    public void recordExportGenerated(String format) {
        increment("carrier.exports.generated", "format", tag(format));
    }

    public void recordExportFailed(String format) {
        increment("carrier.exports.failed", "format", tag(format));
    }

    public void recordNotificationFailure(String integration) {
        increment("notification.dispatch.failures", "integration", tag(integration));
    }

    public void recordWorkflowFailure(String integration) {
        increment("workflow.dispatch.failures", "integration", tag(integration));
    }

    public String supplementalPrometheusScrape() {
        return "# HELP claims_created_total Total claim cases created\n"
                + "# TYPE claims_created_total counter\n"
                + "claims_created_total " + claimCreatedTotal.get() + ".0\n";
    }

    private void registerCounterFamilies() {
        registry.counter("tracking.events.ingested", "carrier", UNKNOWN, "status", UNKNOWN);
        registry.counter("tracking.events.deduped", "carrier", UNKNOWN);
        registry.counter("case.deadline.breaches", "deadline_type", UNKNOWN);
        registry.counter("carrier.exports.generated", "format", UNKNOWN);
        registry.counter("carrier.exports.failed", "format", UNKNOWN);
        registry.counter("notification.dispatch.failures", "integration", UNKNOWN);
        registry.counter("workflow.dispatch.failures", "integration", UNKNOWN);
    }

    private void increment(String name, String tagName, String tagValue) {
        registry.counter(name, tagName, tagValue).increment();
    }

    private static String tag(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        return value.strip().toLowerCase().replaceAll("[^a-z0-9_-]", "_");
    }
}
