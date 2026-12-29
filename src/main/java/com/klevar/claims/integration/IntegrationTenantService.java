package com.klevar.claims.integration;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class IntegrationTenantService {

    private final JdbcTemplate jdbcTemplate;

    public IntegrationTenantService(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<TenantContext> enabledTenant(UUID tenantId, String integrationName) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        String name = requireIntegrationName(integrationName);
        return jdbcTemplate.query("""
                select t.id, t.slug, t.display_name
                from tenants t
                join integration_settings s on s.tenant_id = t.id
                where t.id = ? and t.is_active = true
                  and s.integration_name = ? and s.enabled = true
                """, (rs, rowNum) -> TenantContext.api(
                        rs.getObject("id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("display_name")), tenantId, name)
                .stream().findFirst();
    }

    static final int MAX_ENABLED_TENANTS = 500;

    public List<TenantContext> enabledTenants(String integrationName) {
        String name = requireIntegrationName(integrationName);
        return jdbcTemplate.query("""
                select t.id, t.slug, t.display_name
                from tenants t
                join integration_settings s on s.tenant_id = t.id
                where t.is_active = true and s.integration_name = ? and s.enabled = true
                order by t.created_at asc, t.id asc
                limit ?
                """, (rs, rowNum) -> TenantContext.api(
                        rs.getObject("id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("display_name")), name, MAX_ENABLED_TENANTS);
    }

    private String requireIntegrationName(String integrationName) {
        if (integrationName == null || integrationName.isBlank()) {
            throw new IllegalArgumentException("integrationName is required");
        }
        return integrationName.strip();
    }
}
