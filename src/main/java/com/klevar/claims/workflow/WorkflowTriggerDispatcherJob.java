package com.klevar.claims.workflow;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.lock.DatabaseLockManager;
import com.klevar.claims.integration.IntegrationTenantService;
import com.klevar.claims.observability.ObservabilityMetrics;

@Component
public class WorkflowTriggerDispatcherJob {

    private static final Logger LOGGER = LoggerFactory.getLogger(WorkflowTriggerDispatcherJob.class);

    private static final String LOCK_NAME = "workflow-trigger-dispatcher";
    private static final String INTEGRATION_NAME = "workflow-engine";
    private static final int BATCH_SIZE = 25;

    private final ClaimsRuntimeProperties.WorkflowEngine properties;
    private final JdbcTemplate jdbcTemplate;
    private final WorkflowEngineTriggerClient triggerClient;
    private final IntegrationTenantService tenantService;
    private final DatabaseLockManager lockManager;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final ObservabilityMetrics metrics;

    public WorkflowTriggerDispatcherJob(ClaimsRuntimeProperties runtimeProperties, JdbcTemplate jdbcTemplate,
            WorkflowEngineTriggerClient triggerClient, IntegrationTenantService tenantService,
            DatabaseLockManager lockManager, TransactionTemplate transactionTemplate, ObjectMapper objectMapper,
            Clock clock, ObservabilityMetrics metrics) {
        this.properties = runtimeProperties.integrations().workflowEngine();
        this.jdbcTemplate = jdbcTemplate;
        this.triggerClient = triggerClient;
        this.tenantService = tenantService;
        this.lockManager = lockManager;
        this.transactionTemplate = transactionTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.metrics = metrics;
    }

    public int runOnce() {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return 0;
        }
        Integer processed = transactionTemplate.execute(status -> {
            if (!lockManager.tryAcquireTransactionLock(LOCK_NAME)) {
                return 0;
            }
            return dispatchPendingRows();
        });
        return processed == null ? 0 : processed;
    }

    private int dispatchPendingRows() {
        int processed = 0;
        for (WorkflowTrigger trigger : pendingRows()) {
            if (tenantService.enabledTenant(trigger.tenantId(), INTEGRATION_NAME).isEmpty()) {
                continue;
            }
            processed++;
            try {
                WorkflowEngineTriggerClient.TriggerResponse response = triggerClient.trigger(trigger);
                markTriggered(trigger.id(), trigger.tenantId(), response.resolvedExecutionId());
            } catch (RuntimeException ex) {
                LOGGER.warn("Workflow Engine trigger failed for trigger row {}", trigger.id(), ex);
                markFailed(trigger.id(), trigger.tenantId());
                metrics.recordWorkflowFailure(INTEGRATION_NAME);
            }
        }
        return processed;
    }

    private List<WorkflowTrigger> pendingRows() {
        return jdbcTemplate.query("""
                select w.id, w.tenant_id, w.case_id, w.trigger_type, w.status,
                       w.payload::text, w.external_execution_id
                from workflow_triggers w
                join tenants t on t.id = w.tenant_id and t.is_active = true
                join integration_settings s on s.tenant_id = w.tenant_id
                    and s.integration_name = ? and s.enabled = true
                where w.status = 'pending'
                order by w.created_at asc, w.id asc
                limit ?
                """, (rs, rowNum) -> map(rs), INTEGRATION_NAME, BATCH_SIZE);
    }

    private WorkflowTrigger map(ResultSet rs) throws SQLException {
        return new WorkflowTrigger(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
                rs.getObject("case_id", UUID.class), rs.getString("trigger_type"), rs.getString("status"),
                json(rs.getString("payload")), rs.getString("external_execution_id"));
    }

    private JsonNode json(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (Exception ex) {
            throw new IllegalArgumentException("workflow trigger payload must be valid JSON", ex);
        }
    }

    private void markTriggered(UUID id, UUID tenantId, String executionId) {
        jdbcTemplate.update("""
                update workflow_triggers
                set status = 'triggered', external_execution_id = ?, updated_at = ?
                where id = ? and tenant_id = ?
                """, executionId, now(), id, tenantId);
    }

    private void markFailed(UUID id, UUID tenantId) {
        jdbcTemplate.update("""
                update workflow_triggers set status = 'failed', updated_at = ? where id = ? and tenant_id = ?
                """, now(), id, tenantId);
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now(clock));
    }
}
