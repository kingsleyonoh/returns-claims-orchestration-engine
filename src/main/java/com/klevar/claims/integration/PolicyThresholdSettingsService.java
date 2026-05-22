package com.klevar.claims.integration;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class PolicyThresholdSettingsService {

    public static final String SETTING_NAME = "policy-thresholds";

    private static final ThresholdSettings DEFAULTS = new ThresholdSettings(24, 2, 24, 72);

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public PolicyThresholdSettingsService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public ThresholdSettings get(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select config::text from integration_settings
                where tenant_id = ? and integration_name = ?
                """, (rs, rowNum) -> mapThresholds(rs), tenantContext.tenantId(), SETTING_NAME)
                .stream()
                .findFirst()
                .orElse(DEFAULTS);
    }

    public ThresholdSettings save(TenantContext tenantContext, SaveThresholdSettingsCommand command) {
        requireTenant(tenantContext);
        ThresholdSettings settings = ThresholdSettings.from(command);
        validate(settings);
        Instant now = Instant.now(clock);
        jdbcTemplate.update("""
                insert into integration_settings (
                    tenant_id, integration_name, enabled, config, created_at, updated_at
                ) values (?, ?, true, ?::jsonb, ?, ?)
                on conflict (tenant_id, integration_name) do update
                set enabled = true, config = excluded.config, updated_at = excluded.updated_at
                """, tenantContext.tenantId(), SETTING_NAME, json(settings), Timestamp.from(now), Timestamp.from(now));
        return settings;
    }

    private ThresholdSettings mapThresholds(ResultSet rs) throws SQLException {
        try {
            JsonNode node = objectMapper.readTree(rs.getString("config"));
            return new ThresholdSettings(
                    intValue(node, "autoCaseCreationWindowHours", DEFAULTS.autoCaseCreationWindowHours()),
                    intValue(node, "failedAttemptEscalationThreshold", DEFAULTS.failedAttemptEscalationThreshold()),
                    intValue(node, "carrierDeadlineWarningHours", DEFAULTS.carrierDeadlineWarningHours()),
                    intValue(node, "staleCaseEscalationHours", DEFAULTS.staleCaseEscalationHours()));
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored policy thresholds are invalid", ex);
        }
    }

    private String json(ThresholdSettings settings) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("autoCaseCreationWindowHours", settings.autoCaseCreationWindowHours());
        node.put("failedAttemptEscalationThreshold", settings.failedAttemptEscalationThreshold());
        node.put("carrierDeadlineWarningHours", settings.carrierDeadlineWarningHours());
        node.put("staleCaseEscalationHours", settings.staleCaseEscalationHours());
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception ex) {
            throw new IllegalArgumentException("policy thresholds must be JSON serializable", ex);
        }
    }

    private static int intValue(JsonNode node, String key, int defaultValue) {
        JsonNode value = node == null ? null : node.get(key);
        return value == null || value.isNull() ? defaultValue : value.asInt();
    }

    private static void validate(ThresholdSettings settings) {
        if (settings.autoCaseCreationWindowHours() <= 0
                || settings.failedAttemptEscalationThreshold() <= 0
                || settings.carrierDeadlineWarningHours() <= 0
                || settings.staleCaseEscalationHours() <= 0) {
            throw new IllegalArgumentException("policy threshold values must be positive");
        }
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record SaveThresholdSettingsCommand(Integer autoCaseCreationWindowHours,
            Integer failedAttemptEscalationThreshold, Integer carrierDeadlineWarningHours,
            Integer staleCaseEscalationHours) {
    }

    public record ThresholdSettings(int autoCaseCreationWindowHours, int failedAttemptEscalationThreshold,
            int carrierDeadlineWarningHours, int staleCaseEscalationHours) {
        static ThresholdSettings from(SaveThresholdSettingsCommand command) {
            if (command == null) {
                throw new IllegalArgumentException("policy threshold command is required");
            }
            return new ThresholdSettings(
                    value(command.autoCaseCreationWindowHours()),
                    value(command.failedAttemptEscalationThreshold()),
                    value(command.carrierDeadlineWarningHours()),
                    value(command.staleCaseEscalationHours()));
        }

        private static int value(Integer value) {
            return value == null ? 0 : value;
        }
    }
}
