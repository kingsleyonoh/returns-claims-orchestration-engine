package com.klevar.claims.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class CaseDeadlineScannerScheduler {

    private final CaseDeadlineScannerJob job;

    public CaseDeadlineScannerScheduler(CaseDeadlineScannerJob job) {
        this.job = job;
    }

    @Scheduled(cron = "0 */15 * * * *")
    public void scheduledScan() {
        job.runOnce();
    }
}
