package com.klevar.claims.export;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;

@Component
public class CarrierExportGeneratorJob {

    private static final String LOCK_NAME = "carrier-export-generator";
    private static final int BATCH_SIZE = 25;

    private final CarrierExportRepository repository;
    private final CarrierExportPacketService packetService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CarrierExportGeneratorJob(CarrierExportRepository repository, CarrierExportPacketService packetService,
            DatabaseLockManager lockManager, TransactionTemplate transactionTemplate, ObjectMapper objectMapper,
            Clock clock) {
        this.repository = repository;
        this.packetService = packetService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public int runOnce() {
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            int count = 0;
            for (CarrierExportRepository.QueuedCarrierExport row : repository.queuedWithSnapshot(BATCH_SIZE)) {
                count += generate(row);
            }
            return count;
        });
        return processed == null ? 0 : processed;
    }

    private int generate(CarrierExportRepository.QueuedCarrierExport row) {
        TenantContext tenant = row.tenantContext();
        try {
            JsonNode snapshot = objectMapper.readTree(row.payloadSnapshot());
            Path path = packetService.writePacket(row.tenantId(), row.id(), row.format(), snapshot);
            return repository.markGenerated(tenant, row.id(), path.toString(), Instant.now(clock));
        } catch (Exception ex) {
            repository.markFailed(tenant, row.id(), "Could not write export packet: " + safeMessage(ex),
                    Instant.now(clock));
            return 1;
        }
    }

    private static String safeMessage(Exception ex) {
        return ex.getMessage() == null || ex.getMessage().isBlank() ? ex.getClass().getSimpleName() : ex.getMessage();
    }
}
