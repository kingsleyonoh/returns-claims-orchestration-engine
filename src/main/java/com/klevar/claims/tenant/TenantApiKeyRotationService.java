package com.klevar.claims.tenant;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class TenantApiKeyRotationService {

    private final JdbcTemplate jdbcTemplate;
    private final ApiKeyService apiKeyService;
    private final Clock clock;

    public TenantApiKeyRotationService(JdbcTemplate jdbcTemplate, ApiKeyService apiKeyService, Clock clock) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        if (apiKeyService == null) {
            throw new IllegalArgumentException("apiKeyService is required");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.apiKeyService = apiKeyService;
        this.clock = clock;
    }

    @Transactional
    public TenantApiKeyRotationResult rotate(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
        GeneratedApiKey generatedApiKey = apiKeyService.generate();
        int updated = jdbcTemplate.update("""
                update tenants
                set api_key_hash = ?, updated_at = ?
                where id = ? and is_active = true
                """,
                generatedApiKey.hash(),
                Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId());
        if (updated != 1) {
            throw new TenantAuthorizationException("Tenant is inactive");
        }
        return new TenantApiKeyRotationResult(tenantContext.tenantId(), generatedApiKey.rawKey());
    }

    public record TenantApiKeyRotationResult(UUID tenantId, String apiKey) {
    }
}
