package com.klevar.claims.export;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "claims.jobs.scheduling-enabled", havingValue = "true", matchIfMissing = true)
public class EvidencePacketBuilderScheduler {

    private final EvidencePacketBuilderJob job;

    public EvidencePacketBuilderScheduler(EvidencePacketBuilderJob job) {
        this.job = job;
    }

    @Scheduled(fixedDelayString = "${claims.jobs.evidence-packet-builder-delay-ms:60000}")
    public void scheduledBuild() {
        job.runOnce();
    }
}
