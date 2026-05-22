package com.klevar.claims.operations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimCreateService;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.export.CarrierExport;
import com.klevar.claims.export.CarrierExportGeneratorJob;
import com.klevar.claims.export.CarrierExportService;
import com.klevar.claims.export.EvidencePacketBuilderJob;
import com.klevar.claims.tenant.TenantRegistrationRequest;
import com.klevar.claims.tenant.TenantRegistrationResult;
import com.klevar.claims.tenant.TenantRegistrationService;

@Testcontainers
@SpringBootTest(properties = {
        "claims.environment=test",
        "claims.jobs.scheduling-enabled=false",
        "claims.redis-url=redis://localhost:16379",
        "claims.self-registration-enabled=true",
        "claims.security.session-secret=placeholder-session-secret",
        "claims.security.api-key-pepper=placeholder-api-key-pepper",
        "claims.security.admin-bootstrap.email=admin@example.com",
        "claims.security.admin-bootstrap.password=placeholder-admin-password",
        "claims.tenant-defaults.timezone=Europe/London",
        "claims.tenant-defaults.currency=GBP",
        "claims.storage.local-path=./var/storage",
        "claims.integrations.delivery-gateway.enabled=false",
        "claims.integrations.delivery-gateway.redis-url=redis://localhost:16379",
        "claims.integrations.delivery-gateway.stream=tracking:events",
        "claims.integrations.delivery-gateway.consumer-group=returns-claims-engine",
        "claims.integrations.delivery-gateway.api-url=http://localhost:8081",
        "claims.integrations.delivery-gateway.api-key=",
        "claims.integrations.notification-hub.enabled=false",
        "claims.integrations.notification-hub.url=http://localhost:8090",
        "claims.integrations.notification-hub.api-key=",
        "claims.integrations.workflow-engine.enabled=false",
        "claims.integrations.workflow-engine.url=http://localhost:8091",
        "claims.integrations.workflow-engine.api-key=",
        "claims.integrations.workflow-engine.deadline-escalation-id=placeholder-workflow-id",
        "claims.integrations.workflow-engine.resolution-action-id=placeholder-workflow-id",
        "claims.integrations.dispute-workbench.enabled=false",
        "claims.integrations.dispute-workbench.url=http://localhost:8092",
        "claims.integrations.dispute-workbench.api-key=",
        "claims.observability.metrics-enabled=true",
        "claims.observability.otlp-endpoint=http://localhost:4318",
        "claims.observability.log-level=INFO" })
class CarrierQueuedJobsIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_queued_export_jobs_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    static {
        POSTGRES.start();
        System.setProperty("spring.datasource.url", POSTGRES.getJdbcUrl());
        System.setProperty("spring.datasource.username", POSTGRES.getUsername());
        System.setProperty("spring.datasource.password", POSTGRES.getPassword());
        System.setProperty("claims.database-url", POSTGRES.getJdbcUrl());
    }

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    TenantRegistrationService registrationService;

    @Autowired
    ClaimCreateService claimCreateService;

    @Autowired
    CarrierExportService exportService;

    @Autowired
    EvidencePacketBuilderJob packetBuilderJob;

    @Autowired
    CarrierExportGeneratorJob exportGeneratorJob;

    @BeforeEach
    void cleanDatabase() throws Exception {
        jdbcTemplate.update("truncate table carrier_accounts, tenant_users, tenants restart identity cascade");
        deleteRecursively(Path.of("./var/storage").toAbsolutePath().normalize());
    }

    @Test
    void queuedJobsBuildEvidencePacketSnapshotThenGenerateCarrierExportFile() throws Exception {
        TenantRegistrationResult tenant = registerTenant("queued-export-a");
        ClaimCase claim = createClaim(tenant, "Queued export must include evidence");
        CarrierExport export = exportService.queueForPacketBuild(context(tenant), claim.id(), "json");

        int packetsBuilt = packetBuilderJob.runOnce();
        int filesGenerated = exportGeneratorJob.runOnce();

        assertThat(packetsBuilt).isEqualTo(1);
        assertThat(filesGenerated).isEqualTo(1);
        assertThat(exportStatus(tenant.tenantId(), export.id())).isEqualTo("generated");
        JsonNode snapshot = objectMapper.readTree(payloadSnapshot(tenant.tenantId(), export.id()));
        assertThat(snapshot.path("claim").path("summary").asText()).isEqualTo("Queued export must include evidence");
        assertThat(snapshot.path("evidenceManifest")).hasSize(1);
        Path file = Path.of(filePath(tenant.tenantId(), export.id()));
        assertThat(Files.exists(file)).isTrue();
        assertThat(Files.readString(file)).contains("Queued export must include evidence", "tracking_history");
    }

    @Test
    void exportGeneratorMarksQueuedExportFailedWhenPacketCannotBeWritten() throws Exception {
        TenantRegistrationResult tenant = registerTenant("queued-export-failure");
        ClaimCase claim = createClaim(tenant, "Queued export cannot write");
        CarrierExport export = exportService.queueForPacketBuild(context(tenant), claim.id(), "json");
        packetBuilderJob.runOnce();
        Path exportsDirectory = Path.of("./var/storage").toAbsolutePath().normalize()
                .resolve("tenants").resolve(tenant.tenantId().toString()).resolve("exports");
        Files.createDirectories(exportsDirectory.getParent());
        Files.writeString(exportsDirectory, "not a directory");

        int processed = exportGeneratorJob.runOnce();

        assertThat(processed).isEqualTo(1);
        assertThat(exportStatus(tenant.tenantId(), export.id())).isEqualTo("failed");
        assertThat(failureReason(tenant.tenantId(), export.id())).contains("export packet");
        Files.deleteIfExists(exportsDirectory);
    }

    private TenantRegistrationResult registerTenant(String slug) {
        return registrationService.register(new TenantRegistrationRequest(
                slug, "Sample " + slug, "Legal " + slug, "admin@" + slug + ".example",
                "Admin " + slug, "encoded-password-placeholder", null, null, "test"));
    }

    private ClaimCase createClaim(TenantRegistrationResult tenant, String summary) {
        ClaimCase claim = claimCreateService.create(context(tenant), new ClaimCreateService.CreateClaimCommand(
                null, "delivery_exception", "high", null, null, null, null, null, null, null, summary, "{}"));
        jdbcTemplate.update("""
                insert into evidence_items (tenant_id, case_id, evidence_type, title, created_at, updated_at)
                values (?, ?, 'tracking_history', 'Carrier tracking export', now(), now())
                """, tenant.tenantId(), claim.id());
        return claim;
    }

    private TenantContext context(TenantRegistrationResult tenant) {
        return TenantContext.api(tenant.tenantId(), tenant.slug(), tenant.displayName());
    }

    private String exportStatus(UUID tenantId, UUID exportId) {
        return jdbcTemplate.queryForObject("select status from carrier_exports where tenant_id=? and id=?",
                String.class, tenantId, exportId);
    }

    private String payloadSnapshot(UUID tenantId, UUID exportId) {
        return jdbcTemplate.queryForObject("select payload_snapshot::text from carrier_exports where tenant_id=? and id=?",
                String.class, tenantId, exportId);
    }

    private String filePath(UUID tenantId, UUID exportId) {
        return jdbcTemplate.queryForObject("select file_path from carrier_exports where tenant_id=? and id=?",
                String.class, tenantId, exportId);
    }

    private String failureReason(UUID tenantId, UUID exportId) {
        return jdbcTemplate.queryForObject("select failure_reason from carrier_exports where tenant_id=? and id=?",
                String.class, tenantId, exportId);
    }

    private void deleteRecursively(Path path) throws Exception {
        if (!Files.exists(path)) {
            return;
        }
        try (var paths = Files.walk(path)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
