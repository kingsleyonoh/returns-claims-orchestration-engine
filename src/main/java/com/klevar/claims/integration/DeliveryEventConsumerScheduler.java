package com.klevar.claims.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
class DeliveryEventConsumerScheduler {

    private final DeliveryEventConsumerJob job;

    DeliveryEventConsumerScheduler(DeliveryEventConsumerJob job) {
        this.job = job;
    }

    @Scheduled(fixedDelay = 5_000L, initialDelay = 5_000L)
    void scheduledPoll() {
        job.pollOnce();
    }
}
