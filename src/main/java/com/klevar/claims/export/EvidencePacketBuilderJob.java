package com.klevar.claims.export;

import java.time.Clock;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.api.ErrorSanitizer;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;

@Component
public class EvidencePacketBuilderJob {

    private static final String LOCK_NAME = "evidence-packet-builder";
    private static final int BATCH_SIZE = 25;

    private final CarrierExportRepository repository;
    private final ClaimQueryService claimQueryService;
    private final CarrierExportPacketService packetService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public EvidencePacketBuilderJob(CarrierExportRepository repository, ClaimQueryService claimQueryService,
            CarrierExportPacketService packetService, DatabaseLockManager lockManager,
            TransactionTemplate transactionTemplate, Clock clock) {
        this.repository = repository;
        this.claimQueryService = claimQueryService;
        this.packetService = packetService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public int runOnce() {
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            int count = 0;
            for (CarrierExportRepository.QueuedCarrierExport row : repository.queuedWithoutSnapshot(BATCH_SIZE)) {
                count += buildPacket(row);
            }
            return count;
        });
        return processed == null ? 0 : processed;
    }

    private int buildPacket(CarrierExportRepository.QueuedCarrierExport row) {
        TenantContext tenant = row.tenantContext();
        try {
            ClaimCase claim = claimQueryService.get(tenant, row.claimId());
            JsonNode snapshot = packetService.buildSnapshot(tenant, claim);
            return repository.markPacketBuilt(tenant, row.id(), snapshot.toString(), Instant.now(clock));
        } catch (RuntimeException ex) {
            repository.markFailed(tenant, row.id(), "Could not build evidence packet: " + safeMessage(ex),
                    Instant.now(clock));
            return 1;
        }
    }

    private static String safeMessage(Exception ex) {
        return ErrorSanitizer.safeExceptionMessage(ex, ex.getClass().getSimpleName());
    }
}
