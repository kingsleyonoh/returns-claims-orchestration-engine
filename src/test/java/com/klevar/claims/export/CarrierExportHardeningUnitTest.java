package com.klevar.claims.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.observability.ObservabilityMetrics;

class CarrierExportHardeningUnitTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void resolveContainedExportPathBlocksTraversalSiblingPrefixSymlinksAndMapsMissingToNotFound(@TempDir Path tempDir)
            throws IOException {
        StoragePathResolver resolver = new StoragePathResolver(tempDir);
        CarrierExportPacketService packetService = new CarrierExportPacketService(
                mock(JdbcTemplate.class), new CarrierExportCsvBuilder(), resolver, objectMapper);
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        Path validPath = resolver.resolveTenantPath(tenantA, StorageCategory.EXPORTS, "exp-1.csv");
        Files.createDirectories(validPath.getParent());
        Files.writeString(validPath, "claim_number\nCLM-1\n");

        Path tenantBPath = resolver.resolveTenantPath(tenantB, StorageCategory.EXPORTS, "exp-1.csv");
        Files.createDirectories(tenantBPath.getParent());
        Files.writeString(tenantBPath, "secret-tenant-b");

        Path outsidePath = tempDir.resolve("outside.txt").toAbsolutePath().normalize();
        Files.writeString(outsidePath, "outside-secret");

        Path siblingPrefixPath = tempDir.resolve("tenants")
                .resolve(tenantA.toString())
                .resolve("exports_evil")
                .resolve("leak.csv")
                .toAbsolutePath()
                .normalize();
        Files.createDirectories(siblingPrefixPath.getParent());
        Files.writeString(siblingPrefixPath, "sibling-secret");

        Path dotDotPath = validPath.getParent().resolve("../exports_evil/leak.csv");
        Path nestedDotDotPath = validPath.getParent().resolve("sub/../../outside.txt");
        Path missingValidPath = resolver.resolveTenantPath(tenantA, StorageCategory.EXPORTS, "missing.csv");

        assertThat(packetService.resolveContainedExportPath(tenantA, validPath.toString()))
                .isEqualTo(validPath.toRealPath());
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, tenantBPath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, outsidePath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, siblingPrefixPath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, dotDotPath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, nestedDotDotPath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, missingValidPath.toString()))
                .isInstanceOf(TenantResourceNotFoundException.class)
                .hasMessageContaining("missing");

        Path symlinkPath = validPath.getParent().resolve("escape-link.csv");
        boolean symlinkCreated = false;
        try {
            Files.createSymbolicLink(symlinkPath, outsidePath);
            symlinkCreated = true;
        } catch (UnsupportedOperationException | FileSystemException | SecurityException ignored) {
            // Windows environments without Developer Mode or symlink privilege cannot create OS symlinks
        }
        if (symlinkCreated) {
            assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, symlinkPath.toString()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("outside tenant storage root");
        }

        // Deterministic symlink and real-path escape verification (runs on all OSes, including unprivileged Windows)
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(
                tenantA, validPath.toString(), p -> p.equals(validPath), p -> p))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");

        Path realOutside = outsidePath.toRealPath();
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(
                tenantA, validPath.toString(), p -> false, p -> p.equals(validPath) ? realOutside : p))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");

        // Cross-tenant symlinked ancestor (<storageRoot>/tenants/<tenantA> -> <storageRoot>/tenants/<tenantB>)
        Path tenantsDir = resolver.storageRoot().resolve("tenants");
        Path tenantADir = tenantsDir.resolve(tenantA.toString());
        Path tenantAExportsRoot = tenantADir.resolve(StorageCategory.EXPORTS.pathSegment());
        Path realTenantBExportsRoot = tenantBPath.getParent().toRealPath();
        Path realTenantBFile = tenantBPath.toRealPath();

        assertThatThrownBy(() -> packetService.resolveContainedExportPath(
                tenantA, validPath.toString(), p -> p.equals(tenantsDir), p -> p))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");

        assertThatThrownBy(() -> packetService.resolveContainedExportPath(
                tenantA, validPath.toString(), p -> p.equals(tenantADir), p -> p))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");

        assertThatThrownBy(() -> packetService.resolveContainedExportPath(
                tenantA, validPath.toString(), p -> false, p -> {
                    if (p.equals(tenantAExportsRoot)) {
                        return realTenantBExportsRoot;
                    }
                    if (p.equals(validPath)) {
                        return realTenantBFile;
                    }
                    try {
                        return p.toRealPath();
                    } catch (IOException ex) {
                        throw new IllegalStateException(ex);
                    }
                }))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
    }

    @Test
    void downloadMapsMissingExportFileToNotFoundAndUpdateStatusSanitizesFailureReason(@TempDir Path tempDir) {
        ClaimQueryService claimQueryService = mock(ClaimQueryService.class);
        CarrierExportRepository repository = mock(CarrierExportRepository.class);
        StoragePathResolver resolver = new StoragePathResolver(tempDir);
        CarrierExportPacketService packetService = new CarrierExportPacketService(
                mock(JdbcTemplate.class), new CarrierExportCsvBuilder(), resolver, objectMapper);
        ObservabilityMetrics metrics = mock(ObservabilityMetrics.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        UUID tenantId = UUID.randomUUID();
        UUID claimId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        TenantContext tenant = TenantContext.api(tenantId, "acme", "Acme");
        Path missingPath = resolver.resolveTenantPath(tenantId, StorageCategory.EXPORTS, exportId + ".csv");
        CarrierExport generated = new CarrierExport(exportId, tenantId, claimId, "dhl", "csv", "generated",
                missingPath.toString(), "{}", null, null, NOW, NOW);

        when(repository.get(tenant, exportId)).thenReturn(generated);
        when(repository.markFailed(eq(tenant), eq(exportId), any(), eq(NOW))).thenReturn(1);

        CarrierExportService service = new CarrierExportService(
                claimQueryService, repository, packetService, clock, metrics);

        assertThatThrownBy(() -> service.download(tenant, exportId))
                .isInstanceOf(TenantResourceNotFoundException.class)
                .hasMessageContaining("missing");

        service.updateStatus(tenant, exportId, new CarrierExportService.UpdateStatusCommand(
                "failed",
                "Rejected with {\"api_key\":\"super-secret\"} at /var/storage/packet.csv\r\nredis://u:p@ss@host:6379/0"));

        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(repository).markFailed(eq(tenant), eq(exportId), reasonCaptor.capture(), eq(NOW));
        assertThat(reasonCaptor.getValue())
                .doesNotContain("super-secret")
                .doesNotContain("/var/storage/packet.csv")
                .doesNotContain("p@ss")
                .doesNotContain("\r")
                .doesNotContain("\n")
                .contains("[REDACTED]")
                .contains("[PATH]");
    }

    @Test
    void generateBuildsSnapshotOnceAndSanitizesFilesystemPathsOnFailure() throws Exception {
        ClaimQueryService claimQueryService = mock(ClaimQueryService.class);
        CarrierExportRepository repository = mock(CarrierExportRepository.class);
        CarrierExportPacketService packetService = mock(CarrierExportPacketService.class);
        ObservabilityMetrics metrics = mock(ObservabilityMetrics.class);
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        UUID tenantId = UUID.randomUUID();
        UUID claimId = UUID.randomUUID();
        UUID exportId = UUID.randomUUID();
        TenantContext tenant = TenantContext.api(tenantId, "acme", "Acme");
        ClaimCase claim = new ClaimCase(claimId, tenantId, null, "CLM-1", "return_request", "intake", "high",
                null, null, null, null, null, null, "USD", "summary", "{}", null, NOW, NOW);
        ObjectNode snapshot = objectMapper.createObjectNode().put("carrier", "dhl");
        CarrierExport failedExport = new CarrierExport(exportId, tenantId, claimId, "dhl", "json", "failed",
                null, snapshot.toString(), null, "Could not write export packet: [PATH]", NOW, NOW);

        when(claimQueryService.get(tenant, claimId)).thenReturn(claim);
        when(packetService.buildSnapshot(tenant, claim)).thenReturn(snapshot);
        when(repository.insertQueued(eq(tenant), eq(claimId), eq("dhl"), eq("json"), any(), eq(NOW)))
                .thenReturn(exportId);
        when(packetService.writePacket(tenantId, exportId, "json", snapshot))
                .thenThrow(new IOException("Permission denied: /app/var/storage/tenants/" + tenantId + "/exports"));
        when(repository.get(tenant, exportId)).thenReturn(failedExport);

        CarrierExportService service = new CarrierExportService(
                claimQueryService, repository, packetService, clock, metrics);

        service.generate(tenant, claimId, "json");

        verify(claimQueryService, times(1)).get(tenant, claimId);
        verify(packetService, times(1)).buildSnapshot(tenant, claim);
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(repository).markFailed(eq(tenant), eq(exportId), reasonCaptor.capture(), eq(NOW));
        assertThat(reasonCaptor.getValue())
                .contains("Could not write export packet")
                .doesNotContain("/app/var/storage/tenants/");
    }

    @Test
    void csvBuilderNeutralizesWhitespaceAndControlPrefixedFormulas() {
        CarrierExportCsvBuilder builder = new CarrierExportCsvBuilder();
        ObjectNode snapshot = objectMapper.createObjectNode();
        snapshot.put("carrier", "dhl");
        snapshot.putObject("claim")
                .put("claimNumber", "\n=1+1")
                .put("summary", " =1+1");
        snapshot.putObject("shipment")
                .put("trackingNumber", "  +CMD|' /C calc'!A0")
                .put("currentStatus", "\t=SUM(A1:A2)");
        snapshot.putObject("amounts").put("currency", "USD");
        snapshot.putObject("tenantContact")
                .put("displayName", "\r+SUM(A1:A2)")
                .put("contactEmail", "  plain-text");

        String csv = builder.csv(snapshot);

        assertThat(csv).contains("\"'\n=1+1\"");
        assertThat(csv).contains(",' =1+1,");
        assertThat(csv).contains(",'  +CMD|' /C calc'!A0,");
        assertThat(csv).contains("\"'\r+SUM(A1:A2)\"");
        assertThat(csv).contains(",  plain-text\n");

        ObjectNode tabSnapshot = objectMapper.createObjectNode();
        tabSnapshot.put("carrier", "dhl");
        tabSnapshot.putObject("claim").put("claimNumber", "CLM-2").put("summary", "\t=SUM(A1:A2)");
        tabSnapshot.putObject("shipment").put("trackingNumber", "TRK-2");
        tabSnapshot.putObject("amounts").put("currency", "USD");
        tabSnapshot.putObject("tenantContact").put("displayName", "Acme").put("contactEmail", "a@b.example");

        assertThat(builder.csv(tabSnapshot)).contains(",'\t=SUM(A1:A2),");
    }
}
