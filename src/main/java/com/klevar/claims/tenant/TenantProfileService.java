package com.klevar.claims.tenant;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class TenantProfileService {

    private final JdbcTemplate jdbcTemplate;

    public TenantProfileService(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    public TenantProfile profileFor(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
        return jdbcTemplate.query("""
                select id, slug, display_name, legal_name, timezone, default_currency
                from tenants
                where id = ? and is_active = true
                """,
                (rs, rowNum) -> new TenantProfile(
                        rs.getObject("id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("display_name"),
                        rs.getString("legal_name"),
                        rs.getString("timezone"),
                        rs.getString("default_currency")),
                tenantContext.tenantId())
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantAuthorizationException("Tenant is inactive"));
    }

    public record TenantProfile(
            UUID tenantId,
            String slug,
            String displayName,
            String legalName,
            String timezone,
            String defaultCurrency) {
    }
}
