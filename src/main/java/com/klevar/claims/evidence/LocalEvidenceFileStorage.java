package com.klevar.claims.evidence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;

@Component
public class LocalEvidenceFileStorage implements EvidenceFileStorage {

    private final StoragePathResolver pathResolver;

    public LocalEvidenceFileStorage(StoragePathResolver pathResolver) {
        this.pathResolver = pathResolver;
    }

    @Override
    public StoredEvidenceFile store(UUID tenantId, UUID caseId, StoreEvidenceFileCommand command) {
        require(command != null, "file command is required");
        require(command.fileName() != null && !command.fileName().isBlank(), "fileName is required");
        require(command.bytes() != null, "file bytes are required");
        String safeName = command.fileName().strip().replaceAll("[^A-Za-z0-9._-]", "_");
        String key = caseId + "/" + UUID.randomUUID() + "-" + safeName;
        Path path = pathResolver.resolveTenantPath(tenantId, StorageCategory.EVIDENCE, key);
        try {
            Files.createDirectories(path.getParent());
            Files.write(path, command.bytes());
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to store evidence file", ex);
        }
        String sha256 = sha256(command.bytes());
        return new StoredEvidenceFile("local", "evidence", key, storageRef(key), command.fileName().strip(),
                command.contentType(), command.bytes().length, sha256);
    }

    @Override
    public void delete(UUID tenantId, String storageRef) {
        if (storageRef == null || storageRef.isBlank()) {
            return;
        }
        if (!storageRef.startsWith("local://evidence/")) {
            throw new IllegalArgumentException("storageRef is not managed by local evidence storage");
        }
        Path path = pathResolver.resolveTenantPath(tenantId, StorageCategory.EVIDENCE,
                storageRef.substring("local://evidence/".length()));
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to delete evidence file", ex);
        }
    }

    private static String storageRef(String key) {
        return "local://evidence/" + key;
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to hash evidence file", ex);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
