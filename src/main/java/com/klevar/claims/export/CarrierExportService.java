package com.klevar.claims.export;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.api.ErrorSanitizer;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.observability.ObservabilityMetrics;

@Service
public class CarrierExportService {

    private final ClaimQueryService claimQueryService;
    private final CarrierExportRepository repository;
    private final CarrierExportPacketService packetService;
    private final Clock clock;
    private final ObservabilityMetrics metrics;

    public CarrierExportService(ClaimQueryService claimQueryService, CarrierExportRepository repository,
            CarrierExportPacketService packetService, Clock clock, ObservabilityMetrics metrics) {
        this.claimQueryService = claimQueryService;
        this.repository = repository;
        this.packetService = packetService;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Transactional
    public CarrierExport generate(TenantContext tenantContext, UUID claimId, String requestedFormat) {
        requireTenant(tenantContext);
        String format = normalizeFormat(requestedFormat);
        ClaimCase claim = claimQueryService.get(tenantContext, claimId);
        JsonNode snapshot = packetService.buildSnapshot(tenantContext, claim);
        UUID exportId = repository.insertQueued(tenantContext, claim.id(), snapshot.path("carrier").asText(),
                format, snapshot.toString(), Instant.now(clock));
        try {
            Path path = packetService.writePacket(tenantContext.tenantId(), exportId, format, snapshot);
            repository.markGenerated(tenantContext, exportId, path.toString(), Instant.now(clock));
            metrics.recordExportGenerated(format);
        } catch (IOException | RuntimeException ex) {
            markFailed(tenantContext, exportId, "Could not write export packet: " + safeMessage(ex));
            metrics.recordExportFailed(format);
        }
        return get(tenantContext, exportId);
    }

    public CarrierExport queueForPacketBuild(TenantContext tenantContext, UUID claimId, String requestedFormat) {
        requireTenant(tenantContext);
        String format = normalizeFormat(requestedFormat);
        ClaimCase claim = claimQueryService.get(tenantContext, claimId);
        String carrier = packetService.carrierFor(tenantContext, claim);
        UUID exportId = repository.insertQueued(tenantContext, claim.id(), carrier, format, "{}", Instant.now(clock));
        return get(tenantContext, exportId);
    }

    public CarrierExport queueWithSnapshot(TenantContext tenantContext, UUID claimId, String requestedFormat) {
        requireTenant(tenantContext);
        String format = normalizeFormat(requestedFormat);
        ClaimCase claim = claimQueryService.get(tenantContext, claimId);
        JsonNode snapshot = packetService.buildSnapshot(tenantContext, claim);
        UUID exportId = repository.insertQueued(tenantContext, claim.id(), snapshot.path("carrier").asText(),
                format, snapshot.toString(), Instant.now(clock));
        return get(tenantContext, exportId);
    }

    public List<CarrierExport> listForClaim(TenantContext tenantContext, UUID claimId) {
        requireTenant(tenantContext);
        claimQueryService.get(tenantContext, claimId);
        return repository.listForClaim(tenantContext, claimId);
    }

    public List<CarrierExport> listForTenant(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return repository.listForTenant(tenantContext);
    }

    CarrierExport get(TenantContext tenantContext, UUID exportId) {
        requireTenant(tenantContext);
        return repository.get(tenantContext, exportId);
    }

    public void markFailed(TenantContext tenantContext, UUID exportId, String failureReason) {
        requireTenant(tenantContext);
        repository.markFailed(tenantContext, exportId, truncate(failureReason), Instant.now(clock));
    }

    public CarrierExport updateStatus(TenantContext tenantContext, UUID exportId, UpdateStatusCommand command) {
        requireTenant(tenantContext);
        CarrierExport export = get(tenantContext, exportId);
        String status = command.status().toLowerCase(Locale.ROOT).strip();
        int updated = switch (status) {
            case "submitted" -> repository.markSubmitted(tenantContext, export.id(), Instant.now(clock));
            case "failed" -> {
                metrics.recordExportFailed(export.format());
                String sanitizedReason = ErrorSanitizer.sanitize(command.failureReason(), "Export generation failed");
                yield repository.markFailed(tenantContext, export.id(), truncate(sanitizedReason),
                        Instant.now(clock));
            }
            case "canceled" -> repository.markCanceled(tenantContext, export.id(), Instant.now(clock));
            default -> throw new IllegalArgumentException("Unsupported carrier export status");
        };
        if (updated != 1) {
            throw new IllegalArgumentException("Carrier export cannot transition from " + export.status()
                    + " to " + status);
        }
        return get(tenantContext, exportId);
    }

    public ExportDownload download(TenantContext tenantContext, UUID exportId) throws IOException {
        CarrierExport export = get(tenantContext, exportId);
        if (export.filePath() == null || export.filePath().isBlank()) {
            throw new IllegalArgumentException("Export packet is not available for download");
        }
        Path path = packetService.resolveContainedExportPath(tenantContext.tenantId(), export.filePath());
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new TenantResourceNotFoundException("Export packet file is missing");
        }
        String mediaType = "csv".equals(export.format()) ? "text/csv" : "application/json";
        try {
            return new ExportDownload(export.id() + "." + export.format(), mediaType, Files.readAllBytes(path));
        } catch (NoSuchFileException ex) {
            throw new TenantResourceNotFoundException("Export packet file is missing");
        }
    }

    private static String normalizeFormat(String value) {
        if (value == null || value.isBlank()) {
            return "csv";
        }
        String format = value.toLowerCase(Locale.ROOT).strip();
        if (!List.of("csv", "json").contains(format)) {
            throw new IllegalArgumentException("Unsupported carrier export format");
        }
        return format;
    }

    private static String truncate(String reason) {
        String value = reason == null || reason.isBlank() ? "Export generation failed" : reason.strip();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    private static String safeMessage(Exception ex) {
        return ErrorSanitizer.safeExceptionMessage(ex, ex.getClass().getSimpleName());
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record UpdateStatusCommand(String status, String failureReason) {
    }

    public record ExportDownload(String fileName, String mediaType, byte[] content) {
    }
}
