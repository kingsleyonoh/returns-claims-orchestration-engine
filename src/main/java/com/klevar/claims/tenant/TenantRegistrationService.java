package com.klevar.claims.tenant;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Currency;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.carrier.CarrierDefaultPolicySeeder;
import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class TenantRegistrationService {

    private final ClaimsRuntimeProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final ApiKeyService apiKeyService;
    private final CarrierDefaultPolicySeeder defaultPolicySeeder;
    private final Clock clock;

    public TenantRegistrationService(
            ClaimsRuntimeProperties properties,
            JdbcTemplate jdbcTemplate,
            ApiKeyService apiKeyService,
            Clock clock) {
        this(properties, jdbcTemplate, apiKeyService, new CarrierDefaultPolicySeeder(jdbcTemplate, clock), clock);
    }

    @Autowired
    public TenantRegistrationService(
            ClaimsRuntimeProperties properties,
            JdbcTemplate jdbcTemplate,
            ApiKeyService apiKeyService,
            CarrierDefaultPolicySeeder defaultPolicySeeder,
            Clock clock) {
        if (properties == null) {
            throw new IllegalArgumentException("properties is required");
        }
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        if (apiKeyService == null) {
            throw new IllegalArgumentException("apiKeyService is required");
        }
        if (defaultPolicySeeder == null) {
            throw new IllegalArgumentException("defaultPolicySeeder is required");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
        this.apiKeyService = apiKeyService;
        this.defaultPolicySeeder = defaultPolicySeeder;
        this.clock = clock;
    }

    @Transactional
    public TenantRegistrationResult register(TenantRegistrationRequest request) {
        if (!Boolean.TRUE.equals(properties.selfRegistrationEnabled())) {
            throw new TenantRegistrationDisabledException();
        }
        RegistrationValues values = resolveValues(request);
        GeneratedApiKey generatedApiKey = apiKeyService.generate();
        Instant now = Instant.now(clock);

        try {
            UUID tenantId = insertTenant(values, generatedApiKey.hash(), now);
            UUID adminUserId = insertAdminUser(tenantId, values, now);
            defaultPolicySeeder.seedDefaults(tenantId);
            return new TenantRegistrationResult(
                    tenantId,
                    adminUserId,
                    values.slug(),
                    values.displayName(),
                    values.adminEmail(),
                    generatedApiKey.rawKey());
        } catch (DuplicateKeyException ex) {
            throw new TenantRegistrationConflictException("Tenant slug already exists: " + values.slug());
        }
    }

    private RegistrationValues resolveValues(TenantRegistrationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        String timezone = request.timezone() == null
                ? properties.tenantDefaults().timezone()
                : request.timezone();
        String currency = request.defaultCurrency() == null
                ? properties.tenantDefaults().currency()
                : request.defaultCurrency();
        ZoneId.of(timezone);
        Currency.getInstance(currency);
        return new RegistrationValues(
                request.slug(),
                request.displayName(),
                request.legalName(),
                request.adminEmail(),
                request.adminDisplayName(),
                request.adminPasswordHash(),
                timezone,
                currency,
                request.selfRegistrationSource());
    }

    private UUID insertTenant(RegistrationValues values, String apiKeyHash, Instant now) {
        return jdbcTemplate.queryForObject("""
                insert into tenants (
                    slug, display_name, legal_name, api_key_hash, timezone,
                    default_currency, self_registration_source, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class,
                values.slug(),
                values.displayName(),
                values.legalName(),
                apiKeyHash,
                values.timezone(),
                values.defaultCurrency(),
                values.source(),
                Timestamp.from(now),
                Timestamp.from(now));
    }

    private UUID insertAdminUser(UUID tenantId, RegistrationValues values, Instant now) {
        return jdbcTemplate.queryForObject("""
                insert into tenant_users (
                    tenant_id, email, display_name, role, password_hash, created_at, updated_at
                ) values (?, ?, ?, 'admin', ?, ?, ?)
                returning id
                """,
                UUID.class,
                tenantId,
                values.adminEmail(),
                values.adminDisplayName(),
                values.adminPasswordHash(),
                Timestamp.from(now),
                Timestamp.from(now));
    }

    private record RegistrationValues(
            String slug,
            String displayName,
            String legalName,
            String adminEmail,
            String adminDisplayName,
            String adminPasswordHash,
            String timezone,
            String defaultCurrency,
            String source) {
    }
}
