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
import com.klevar.claims.common.storage.StorageCategory;
import com.klevar.claims.common.storage.StoragePathResolver;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.observability.ObservabilityMetrics;

class CarrierExportHardeningUnitTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void resolveContainedExportPathBlocksPathsOutsideTenantExportsRoot(@TempDir Path tempDir) {
        StoragePathResolver resolver = new StoragePathResolver(tempDir);
        CarrierExportPacketService packetService = new CarrierExportPacketService(
                mock(JdbcTemplate.class), new CarrierExportCsvBuilder(), resolver, objectMapper);
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();
        Path validPath = resolver.resolveTenantPath(tenantA, StorageCategory.EXPORTS, "exp-1.csv");
        Path tenantBPath = resolver.resolveTenantPath(tenantB, StorageCategory.EXPORTS, "exp-1.csv");
        Path outsidePath = tempDir.resolve("outside.txt").toAbsolutePath().normalize();

        assertThat(packetService.resolveContainedExportPath(tenantA, validPath.toString())).isEqualTo(validPath);
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, tenantBPath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
        assertThatThrownBy(() -> packetService.resolveContainedExportPath(tenantA, outsidePath.toString()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside tenant storage root");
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
    void csvBuilderNeutralizesTabAndCarriageReturnFormulas() {
        CarrierExportCsvBuilder builder = new CarrierExportCsvBuilder();
        ObjectNode snapshot = objectMapper.createObjectNode();
        snapshot.put("carrier", "dhl");
        snapshot.putObject("claim").put("claimNumber", "CLM-1").put("summary", "\t=1+1");
        snapshot.putObject("shipment").put("trackingNumber", "\r+SUM(A1:A2)");
        snapshot.putObject("amounts").put("currency", "USD");
        snapshot.putObject("tenantContact").put("displayName", "Acme").put("contactEmail", "a@b.example");

        String csv = builder.csv(snapshot);

        assertThat(csv).contains("'\t=1+1");
        assertThat(csv).contains("\"'\r+SUM(A1:A2)\"");
    }
}
