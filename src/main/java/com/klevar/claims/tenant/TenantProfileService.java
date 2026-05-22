package com.klevar.claims.tenant;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class TenantProfileService {

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public TenantProfileService(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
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

    public TenantProfile updateProfile(TenantContext tenantContext, UpdateTenantProfileCommand command) {
        if (tenantContext == null || command == null) {
            throw new IllegalArgumentException("tenantContext and command are required");
        }
        String displayName = requireText(command.displayName(), "displayName");
        String legalName = blankToNull(command.legalName());
        String timezone = requireText(command.timezone(), "timezone");
        String currency = requireText(command.defaultCurrency(), "defaultCurrency").toUpperCase();
        ZoneId.of(timezone);
        Currency.getInstance(currency);
        jdbcTemplate.update("""
                update tenants
                set display_name = ?, legal_name = ?, timezone = ?, default_currency = ?, updated_at = ?
                where id = ? and is_active = true
                """,
                displayName,
                legalName,
                timezone,
                currency,
                Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId());
        return profileFor(tenantContext);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public record UpdateTenantProfileCommand(
            String displayName,
            String legalName,
            String timezone,
            String defaultCurrency) {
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
