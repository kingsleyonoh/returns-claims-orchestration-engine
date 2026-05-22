package com.klevar.claims.evidence;

import java.util.UUID;

public interface EvidenceFileStorage {

    StoredEvidenceFile store(UUID tenantId, UUID caseId, StoreEvidenceFileCommand command);

    void delete(UUID tenantId, String storageRef);

    record StoreEvidenceFileCommand(String fileName, String contentType, byte[] bytes) {
    }

    record StoredEvidenceFile(String provider, String bucket, String key, String storageRef, String fileName,
            String contentType, long byteSize, String sha256) {
    }
}
