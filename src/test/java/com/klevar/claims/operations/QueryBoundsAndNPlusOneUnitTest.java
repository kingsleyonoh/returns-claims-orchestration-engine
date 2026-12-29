package com.klevar.claims.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.carrier.CarrierAccountService;
import com.klevar.claims.claim.ClaimCase;
import com.klevar.claims.claim.ClaimQueryService;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.IntegrationTenantService;
import com.klevar.claims.integration.PolicyThresholdSettingsService;
import com.klevar.claims.notification.NotificationOutboxService;
import com.klevar.claims.observability.ObservabilityMetrics;
import com.klevar.claims.shipment.ShipmentQueryService;
import com.klevar.claims.tenant.TenantUserService;
import com.klevar.claims.workflow.WorkflowTriggerService;

class QueryBoundsAndNPlusOneUnitTest {

    private static final Instant NOW = Instant.parse("2026-05-20T12:00:00Z");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @SuppressWarnings("unchecked")
    void staleCaseEscalatorChecksIntegrationsOncePerTenantAndUsesAtomicBatchUpdate() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PolicyThresholdSettingsService thresholds = mock(PolicyThresholdSettingsService.class);
        NotificationOutboxService notifications = mock(NotificationOutboxService.class);
        WorkflowTriggerService workflows = mock(WorkflowTriggerService.class);
        DatabaseLockManager lockManager = mock(DatabaseLockManager.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);

        UUID tenantId = UUID.randomUUID();
        TenantContext tenant = TenantContext.api(tenantId, "acme", "Acme");
        ClaimCase claim1 = sampleClaim(tenantId, "CLM-1");
        ClaimCase claim2 = sampleClaim(tenantId, "CLM-2");

        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        when(lockManager.tryAcquireTransactionLock("stale-case-escalator")).thenReturn(true);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq(500)))
                .thenReturn(List.of(tenant));
        when(thresholds.get(tenant)).thenReturn(new PolicyThresholdSettingsService.ThresholdSettings(24, 2, 24, 72));
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq(tenantId), any(), eq(100), any(), eq(tenantId)))
                .thenReturn(List.of(claim1, claim2));
        when(notifications.isEnabledForTenant(tenant)).thenReturn(true);
        when(workflows.isEnabledForTenant(tenant)).thenReturn(true);

        StaleCaseEscalatorJob job = new StaleCaseEscalatorJob(
                jdbcTemplate, thresholds, notifications, workflows, lockManager, tx, objectMapper, clock);

        int count = job.runOnce();

        assertThat(count).isEqualTo(2);
        verify(notifications, times(1)).isEnabledForTenant(tenant);
        verify(workflows, times(1)).isEnabledForTenant(tenant);
        verify(notifications, times(2)).enqueueClaimLifecycleEventForEnabledTenant(eq(tenant), eq("claim.evidence_needed"), any());
        verify(workflows, times(2)).queueDeadlineEscalationForEnabledTenant(eq(tenant), any(), any());

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), eq(tenantId), any(), eq(100), any(), eq(tenantId));
        assertThat(sqlCaptor.getValue().toLowerCase())
                .contains("with stale as", "update claim_cases", "returning", "limit ?", "for update skip locked");
    }

    @Test
    @SuppressWarnings("unchecked")
    void caseDeadlineScannerChecksIntegrationsOncePerTenantInsteadOfPerClaim() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PolicyThresholdSettingsService thresholds = mock(PolicyThresholdSettingsService.class);
        NotificationOutboxService notifications = mock(NotificationOutboxService.class);
        WorkflowTriggerService workflows = mock(WorkflowTriggerService.class);
        DatabaseLockManager lockManager = mock(DatabaseLockManager.class);
        TransactionTemplate tx = mock(TransactionTemplate.class);
        ObservabilityMetrics metrics = mock(ObservabilityMetrics.class);

        UUID tenantId = UUID.randomUUID();
        TenantContext tenant = TenantContext.api(tenantId, "acme", "Acme");
        ClaimCase claim1 = sampleClaim(tenantId, "CLM-1");
        ClaimCase claim2 = sampleClaim(tenantId, "CLM-2");

        when(tx.execute(any())).thenAnswer(inv -> {
            TransactionCallback<?> cb = inv.getArgument(0);
            return cb.doInTransaction(null);
        });
        when(lockManager.tryAcquireTransactionLock("case-deadline-scanner")).thenReturn(true);
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq(500)))
                .thenReturn(List.of(tenant));
        when(thresholds.get(tenant)).thenReturn(new PolicyThresholdSettingsService.ThresholdSettings(24, 2, 24, 72));
        when(jdbcTemplate.query(anyString(), any(RowMapper.class), eq(tenantId), any(), eq(100)))
                .thenReturn(List.of(claim1, claim2));
        when(notifications.isEnabledForTenant(tenant)).thenReturn(true);
        when(workflows.isEnabledForTenant(tenant)).thenReturn(false);
        when(notifications.enqueueClaimLifecycleEventForEnabledTenant(eq(tenant), eq("claim.deadline_approaching"), any()))
                .thenReturn(true);

        CaseDeadlineScannerJob job = new CaseDeadlineScannerJob(
                jdbcTemplate, thresholds, notifications, workflows, lockManager, tx, objectMapper, clock, metrics);

        int count = job.runOnce();

        assertThat(count).isEqualTo(2);
        verify(notifications, times(1)).isEnabledForTenant(tenant);
        verify(workflows, times(1)).isEnabledForTenant(tenant);
        verify(notifications, times(2)).enqueueClaimLifecycleEventForEnabledTenant(eq(tenant), eq("claim.deadline_approaching"), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void listQueriesEnforceExplicitLimitClauses() {
        TenantContext tenant = TenantContext.api(UUID.randomUUID(), "acme", "Acme");

        JdbcTemplate claimJdbc = mock(JdbcTemplate.class);
        when(claimJdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new ClaimQueryService(claimJdbc, clock).list(tenant);
        assertLastSqlHasLimit(claimJdbc);

        JdbcTemplate shipmentJdbc = mock(JdbcTemplate.class);
        when(shipmentJdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new ShipmentQueryService(shipmentJdbc).list(tenant);
        assertLastSqlHasLimit(shipmentJdbc);

        JdbcTemplate userJdbc = mock(JdbcTemplate.class);
        when(userJdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new TenantUserService(userJdbc, clock).list(tenant);
        assertLastSqlHasLimit(userJdbc);

        JdbcTemplate carrierJdbc = mock(JdbcTemplate.class);
        when(carrierJdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new CarrierAccountService(carrierJdbc, objectMapper, clock).list(tenant);
        assertLastSqlHasLimit(carrierJdbc);

        JdbcTemplate integrationJdbc = mock(JdbcTemplate.class);
        when(integrationJdbc.query(anyString(), any(RowMapper.class), any(), any())).thenReturn(List.of());
        new IntegrationTenantService(integrationJdbc).enabledTenants("notification-hub");
        assertLastSqlHasLimit(integrationJdbc);
    }

    @SuppressWarnings("unchecked")
    private static void assertLastSqlHasLimit(JdbcTemplate jdbcTemplate) {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), any(RowMapper.class), any(), any());
        assertThat(sqlCaptor.getValue().toLowerCase()).contains("limit ?");
    }

    private ClaimCase sampleClaim(UUID tenantId, String claimNumber) {
        return new ClaimCase(UUID.randomUUID(), tenantId, null, claimNumber, "delivery_exception",
                "waiting_evidence", "high", null, NOW.plusSeconds(3600), null, null, null, null,
                "USD", "summary", "{}", null, NOW, NOW);
    }
}
