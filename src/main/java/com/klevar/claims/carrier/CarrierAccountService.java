package com.klevar.claims.carrier;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class CarrierAccountService {

    private static final Set<String> CARRIERS = Set.of("dhl", "dpd", "gls", "manual");
    private static final Set<String> FORMATS = Set.of("csv", "json");
    static final int DEFAULT_LIST_LIMIT = 200;

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CarrierAccountService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, Clock clock) {
        if (jdbcTemplate == null || objectMapper == null || clock == null) {
            throw new IllegalArgumentException("jdbcTemplate, objectMapper and clock are required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public List<CarrierAccount> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select id, carrier, display_name, claims_portal_url, claim_deadline_days,
                       evidence_requirements::text, export_format, enabled, created_at, updated_at
                from carrier_accounts
                where tenant_id = ?
                order by carrier asc, display_name asc
                limit ?
                """, (rs, rowNum) -> new CarrierAccount(
                        rs.getObject("id", UUID.class),
                        rs.getString("carrier"),
                        rs.getString("display_name"),
                        rs.getString("claims_portal_url"),
                        rs.getInt("claim_deadline_days"),
                        rs.getString("evidence_requirements"),
                        rs.getString("export_format"),
                        rs.getBoolean("enabled"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(), DEFAULT_LIST_LIMIT);
    }

    @Transactional
    public CarrierAccount create(TenantContext tenantContext, CreateCarrierAccountCommand command) {
        requireTenant(tenantContext);
        CarrierValues values = CarrierValues.from(command, objectMapper);
        Instant now = Instant.now(clock);
        try {
            UUID id = jdbcTemplate.queryForObject("""
                    insert into carrier_accounts (
                        tenant_id, carrier, display_name, claims_portal_url, claim_deadline_days,
                        evidence_requirements, export_format, enabled, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?::jsonb, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    tenantContext.tenantId(), values.carrier(), values.displayName(), values.claimsPortalUrl(),
                    values.claimDeadlineDays(), values.evidenceRequirements(), values.exportFormat(),
                    values.enabled(), Timestamp.from(now), Timestamp.from(now));
            return get(tenantContext, id);
        } catch (DuplicateKeyException ex) {
            throw new TenantResourceConflictException("Carrier account already exists for tenant");
        }
    }

    @Transactional
    public CarrierAccount update(TenantContext tenantContext, UUID id, UpdateCarrierAccountCommand command) {
        requireTenant(tenantContext);
        if (id == null) {
            throw new IllegalArgumentException("id is required");
        }
        CarrierAccount existing = get(tenantContext, id);
        CarrierValues values = CarrierValues.from(existing.carrier(), command, objectMapper);
        int updated = jdbcTemplate.update("""
                update carrier_accounts
                set display_name = ?, claims_portal_url = ?, claim_deadline_days = ?,
                    evidence_requirements = ?::jsonb, export_format = ?, enabled = ?, updated_at = ?
                where tenant_id = ? and id = ?
                """,
                values.displayName(), values.claimsPortalUrl(), values.claimDeadlineDays(),
                values.evidenceRequirements(), values.exportFormat(), values.enabled(),
                Timestamp.from(Instant.now(clock)), tenantContext.tenantId(), id);
        if (updated != 1) {
            throw new TenantResourceNotFoundException("Carrier account was not found for tenant");
        }
        return get(tenantContext, id);
    }

    @Transactional
    public void delete(TenantContext tenantContext, UUID id) {
        requireTenant(tenantContext);
        int deleted = jdbcTemplate.update("delete from carrier_accounts where tenant_id = ? and id = ?",
                tenantContext.tenantId(), id);
        if (deleted != 1) {
            throw new TenantResourceNotFoundException("Carrier account was not found for tenant");
        }
    }

    private CarrierAccount get(TenantContext tenantContext, UUID id) {
        return jdbcTemplate.query("""
                select id, carrier, display_name, claims_portal_url, claim_deadline_days,
                       evidence_requirements::text, export_format, enabled, created_at, updated_at
                from carrier_accounts
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> new CarrierAccount(
                        rs.getObject("id", UUID.class), rs.getString("carrier"), rs.getString("display_name"),
                        rs.getString("claims_portal_url"), rs.getInt("claim_deadline_days"),
                        rs.getString("evidence_requirements"), rs.getString("export_format"),
                        rs.getBoolean("enabled"), rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()), tenantContext.tenantId(), id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("Carrier account was not found for tenant"));
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) throw new IllegalArgumentException("tenantContext is required");
    }

    public record CreateCarrierAccountCommand(String carrier, String displayName, String claimsPortalUrl,
            Integer claimDeadlineDays, String evidenceRequirements, String exportFormat, Boolean enabled) {}

    public record UpdateCarrierAccountCommand(String displayName, String claimsPortalUrl,
            Integer claimDeadlineDays, String evidenceRequirements, String exportFormat, Boolean enabled) {}

    public record CarrierAccount(UUID id, String carrier, String displayName, String claimsPortalUrl,
            int claimDeadlineDays, String evidenceRequirements, String exportFormat, boolean enabled,
            Instant createdAt, Instant updatedAt) {}

    private record CarrierValues(String carrier, String displayName, String claimsPortalUrl,
            int claimDeadlineDays, String evidenceRequirements, String exportFormat, boolean enabled) {

        static CarrierValues from(CreateCarrierAccountCommand command, ObjectMapper objectMapper) {
            return new CarrierValues(normalize(command.carrier(), CARRIERS, "carrier"), requireText(command.displayName()),
                    stripNullable(command.claimsPortalUrl()), positive(command.claimDeadlineDays()),
                    json(command.evidenceRequirements(), objectMapper), normalize(command.exportFormat(), FORMATS, "exportFormat"),
                    command.enabled() == null || command.enabled());
        }

        static CarrierValues from(String carrier, UpdateCarrierAccountCommand command, ObjectMapper objectMapper) {
            return new CarrierValues(carrier, requireText(command.displayName()), stripNullable(command.claimsPortalUrl()),
                    positive(command.claimDeadlineDays()), json(command.evidenceRequirements(), objectMapper),
                    normalize(command.exportFormat(), FORMATS, "exportFormat"), command.enabled() == null || command.enabled());
        }
    }

    private static String normalize(String value, Set<String> allowed, String field) {
        String normalized = requireText(value).toLowerCase(Locale.ROOT);
        if (!allowed.contains(normalized)) {
            throw new IllegalArgumentException(field + " is not supported");
        }
        return normalized;
    }

    private static String requireText(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("text value is required");
        }
        return value.strip();
    }

    private static String stripNullable(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static int positive(Integer value) {
        int resolved = value == null ? 14 : value;
        if (resolved <= 0) throw new IllegalArgumentException("claimDeadlineDays must be positive");
        return resolved;
    }

    private static String json(String value, ObjectMapper objectMapper) {
        String resolved = value == null || value.isBlank() ? "{}" : value;
        try {
            objectMapper.readTree(resolved);
            return resolved;
        } catch (Exception ex) {
            throw new IllegalArgumentException("evidenceRequirements must be valid JSON");
        }
    }
}
