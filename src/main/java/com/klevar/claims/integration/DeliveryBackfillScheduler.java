package com.klevar.claims.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
class DeliveryBackfillScheduler {

    private final DeliveryBackfillJob job;

    DeliveryBackfillScheduler(DeliveryBackfillJob job) {
        this.job = job;
    }

    @Scheduled(cron = "0 0 * * * *")
    void scheduledBackfill() {
        job.runOnce();
    }
}
