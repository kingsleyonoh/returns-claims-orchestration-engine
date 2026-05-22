package com.klevar.claims.export;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class CarrierExportGeneratorScheduler {

    private final CarrierExportGeneratorJob job;

    public CarrierExportGeneratorScheduler(CarrierExportGeneratorJob job) {
        this.job = job;
    }

    @Scheduled(fixedDelayString = "${claims.jobs.carrier-export-generator-delay-ms:60000}")
    public void scheduledGenerate() {
        job.runOnce();
    }
}
