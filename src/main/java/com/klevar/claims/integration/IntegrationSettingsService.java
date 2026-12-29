package com.klevar.claims.integration;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class IntegrationSettingsService {

    private final JdbcTemplate jdbcTemplate;
    private final ClaimsRuntimeProperties.Integrations integrations;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public IntegrationSettingsService(JdbcTemplate jdbcTemplate, ClaimsRuntimeProperties runtimeProperties,
            ObjectMapper objectMapper, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.integrations = runtimeProperties.integrations();
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public List<IntegrationSetting> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        Map<String, StoredSetting> stored = jdbcTemplate.query("""
                select integration_name, enabled, config::text, created_at, updated_at
                from integration_settings where tenant_id = ?
                """, (rs, rowNum) -> mapStored(rs), tenantContext.tenantId())
                .stream().collect(Collectors.toMap(StoredSetting::name, Function.identity()));
        return IntegrationName.ordered().stream()
                .map(name -> toSetting(name, stored.get(name.value())))
                .toList();
    }

    public IntegrationSetting patch(TenantContext tenantContext, String integrationName, PatchCommand command) {
        requireTenant(tenantContext);
        if (command == null) {
            throw new IllegalArgumentException("command is required");
        }
        IntegrationName name = IntegrationName.from(integrationName);
        String config = json(command.config());
        Instant now = Instant.now(clock);
        StoredSetting saved = jdbcTemplate.queryForObject("""
                insert into integration_settings (
                    tenant_id, integration_name, enabled, config, created_at, updated_at
                ) values (?, ?, ?, ?::jsonb, ?, ?)
                on conflict (tenant_id, integration_name) do update
                set enabled = excluded.enabled, config = excluded.config, updated_at = excluded.updated_at
                returning integration_name, enabled, config::text, created_at, updated_at
                """, (rs, rowNum) -> mapStored(rs), tenantContext.tenantId(), name.value(), command.enabled(), config,
                Timestamp.from(now), Timestamp.from(now));
        return toSetting(name, saved);
    }

    private IntegrationSetting toSetting(IntegrationName name, StoredSetting stored) {
        if (stored == null) {
            return new IntegrationSetting(name.value(), false, name.runtimeEnabled(integrations), objectMapper.createObjectNode(),
                    null, null);
        }
        return new IntegrationSetting(stored.name(), stored.enabled(), name.runtimeEnabled(integrations), readJson(stored.config()),
                stored.createdAt(), stored.updatedAt());
    }

    private StoredSetting mapStored(ResultSet rs) throws SQLException {
        return new StoredSetting(rs.getString("integration_name"), rs.getBoolean("enabled"), rs.getString("config"),
                rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
    }

    private String json(JsonNode node) {
        try {
            return node == null || node.isNull() ? "{}" : objectMapper.writeValueAsString(node);
        } catch (Exception ex) {
            throw new IllegalArgumentException("integration config must be valid JSON");
        }
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
        } catch (Exception ex) {
            throw new IllegalArgumentException("stored integration config is invalid", ex);
        }
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    public record PatchCommand(boolean enabled, JsonNode config) {
    }

    public record IntegrationSetting(String name, boolean enabled, boolean runtimeEnabled, JsonNode config,
            Instant createdAt, Instant updatedAt) {
    }

    private record StoredSetting(String name, boolean enabled, String config, Instant createdAt, Instant updatedAt) {
    }
}
