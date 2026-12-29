package com.klevar.claims.workflow;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.tenant.TenantContext;
import com.klevar.claims.integration.IntegrationTenantService;
import com.klevar.claims.resolution.ResolutionAction;

@Service
public class WorkflowTriggerService {

    private static final String INTEGRATION_NAME = "workflow-engine";

    private final JdbcTemplate jdbcTemplate;
    private final ClaimsRuntimeProperties.WorkflowEngine properties;
    private final IntegrationTenantService tenantService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public WorkflowTriggerService(JdbcTemplate jdbcTemplate, ClaimsRuntimeProperties runtimeProperties,
            IntegrationTenantService tenantService, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = runtimeProperties.integrations().workflowEngine();
        this.tenantService = tenantService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public void queueResolutionAction(TenantContext tenantContext, ResolutionAction action) {
        requireTenant(tenantContext);
        if (action == null) {
            throw new IllegalArgumentException("action is required");
        }
        if (!workflowEnabledForTenant(tenantContext)) {
            return;
        }
        insert(tenantContext.tenantId(), action.caseId(), "resolution_action", payloadFor(action));
    }

    public boolean isEnabledForTenant(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return workflowEnabledForTenant(tenantContext);
    }

    public boolean queueDeadlineEscalation(TenantContext tenantContext, UUID claimId, JsonNode payload) {
        requireTenant(tenantContext);
        if (claimId == null) {
            throw new IllegalArgumentException("claimId is required");
        }
        if (!workflowEnabledForTenant(tenantContext)) {
            return false;
        }
        return insertIfAbsent(tenantContext.tenantId(), claimId, "deadline_escalation", json(payload)) == 1;
    }

    public boolean queueDeadlineEscalationForEnabledTenant(TenantContext tenantContext, UUID claimId, JsonNode payload) {
        requireTenant(tenantContext);
        if (claimId == null) {
            throw new IllegalArgumentException("claimId is required");
        }
        if (!Boolean.TRUE.equals(properties.enabled())) {
            return false;
        }
        return insertIfAbsent(tenantContext.tenantId(), claimId, "deadline_escalation", json(payload)) == 1;
    }

    private boolean workflowEnabledForTenant(TenantContext tenantContext) {
        return Boolean.TRUE.equals(properties.enabled())
                && tenantService.enabledTenant(tenantContext.tenantId(), INTEGRATION_NAME).isPresent();
    }

    private void insert(UUID tenantId, UUID claimId, String triggerType, String payload) {
        Instant now = Instant.now(clock);
        jdbcTemplate.update("""
                insert into workflow_triggers (
                    tenant_id, case_id, trigger_type, status, payload, created_at, updated_at
                ) values (?, ?, ?, 'pending', ?::jsonb, ?, ?)
                """, tenantId, claimId, triggerType, payload, Timestamp.from(now), Timestamp.from(now));
    }

    private int insertIfAbsent(UUID tenantId, UUID claimId, String triggerType, String payload) {
        Instant now = Instant.now(clock);
        return jdbcTemplate.update("""
                insert into workflow_triggers (
                    tenant_id, case_id, trigger_type, status, payload, created_at, updated_at
                )
                select ?, ?, ?, 'pending', ?::jsonb, ?, ?
                where not exists (
                    select 1 from workflow_triggers
                    where tenant_id=? and case_id=? and trigger_type=?
                      and status in ('pending', 'triggered')
                )
                """, tenantId, claimId, triggerType, payload, Timestamp.from(now), Timestamp.from(now),
                tenantId, claimId, triggerType);
    }

    private String payloadFor(ResolutionAction action) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of(
                    "resolutionActionId", action.id().toString(),
                    "actionType", action.actionType(),
                    "idempotencyKey", action.idempotencyKey(),
                    "payload", objectMapper.readTree(action.payload())));
        } catch (Exception ex) {
            throw new IllegalArgumentException("resolution action payload must be valid JSON", ex);
        }
    }

    private String json(JsonNode payload) {
        try {
            return payload == null || payload.isNull() ? "{}" : objectMapper.writeValueAsString(payload);
        } catch (Exception ex) {
            throw new IllegalArgumentException("workflow payload must be valid JSON", ex);
        }
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }
}
