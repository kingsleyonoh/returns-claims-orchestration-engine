package com.klevar.claims.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

import com.klevar.claims.export.CarrierExportGeneratorScheduler;
import com.klevar.claims.export.EvidencePacketBuilderScheduler;

class OperationsJobSchedulingTest {

    @Test
    void deadlineAndStaleSchedulersUsePrdCadences() throws Exception {
        assertThat(scheduled(CaseDeadlineScannerScheduler.class, "scheduledScan").cron())
                .isEqualTo("0 */15 * * * *");
        assertThat(scheduled(StaleCaseEscalatorScheduler.class, "scheduledEscalation").cron())
                .isEqualTo("0 0 * * * *");
    }

    @Test
    void queuedExportSchedulersAreRegisteredForBackgroundProcessing() throws Exception {
        assertThat(scheduled(EvidencePacketBuilderScheduler.class, "scheduledBuild").fixedDelayString())
                .isEqualTo("${claims.jobs.evidence-packet-builder-delay-ms:60000}");
        assertThat(scheduled(CarrierExportGeneratorScheduler.class, "scheduledGenerate").fixedDelayString())
                .isEqualTo("${claims.jobs.carrier-export-generator-delay-ms:60000}");
    }

    private Scheduled scheduled(Class<?> schedulerClass, String methodName) throws NoSuchMethodException {
        Method method = schedulerClass.getDeclaredMethod(methodName);
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertThat(scheduled).as("%s.%s must be scheduled", schedulerClass.getSimpleName(), methodName)
                .isNotNull();
        return scheduled;
    }
}
