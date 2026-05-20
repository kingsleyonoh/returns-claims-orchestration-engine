package com.klevar.claims.workflow;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
class WorkflowTriggerDispatcherScheduler {

    private final WorkflowTriggerDispatcherJob job;

    WorkflowTriggerDispatcherScheduler(WorkflowTriggerDispatcherJob job) {
        this.job = job;
    }

    @Scheduled(cron = "0 * * * * *")
    void scheduledDispatch() {
        job.runOnce();
    }
}
