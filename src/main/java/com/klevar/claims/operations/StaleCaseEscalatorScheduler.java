package com.klevar.claims.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class StaleCaseEscalatorScheduler {

    private final StaleCaseEscalatorJob job;

    public StaleCaseEscalatorScheduler(StaleCaseEscalatorJob job) {
        this.job = job;
    }

    @Scheduled(cron = "0 0 * * * *")
    public void scheduledEscalation() {
        job.runOnce();
    }
}
