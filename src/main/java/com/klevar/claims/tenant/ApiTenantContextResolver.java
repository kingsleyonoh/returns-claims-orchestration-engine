package com.klevar.claims.tenant;

import java.util.Optional;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class ApiTenantContextResolver {

    public static final String API_KEY_HEADER = "X-API-Key";
    public static final String TENANT_CONTEXT_ATTRIBUTE = ApiTenantContextResolver.class.getName() + ".tenantContext";

    private final JdbcTemplate jdbcTemplate;
    private final ApiKeyService apiKeyService;

    public ApiTenantContextResolver(JdbcTemplate jdbcTemplate, ApiKeyService apiKeyService) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        if (apiKeyService == null) {
            throw new IllegalArgumentException("apiKeyService is required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.apiKeyService = apiKeyService;
    }

    public TenantContext resolve(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        Object cached = request.getAttribute(TENANT_CONTEXT_ATTRIBUTE);
        if (cached instanceof TenantContext tenantContext) {
            return tenantContext;
        }
        String rawApiKey = request.getHeader(API_KEY_HEADER);
        if (!hasText(rawApiKey)) {
            throw new TenantAuthenticationException("API key is required");
        }
        TenantContext tenantContext = findActiveTenant(rawApiKey.strip())
                .orElseThrow(() -> new TenantAuthenticationException("Invalid API key"));
        request.setAttribute(TENANT_CONTEXT_ATTRIBUTE, tenantContext);
        return tenantContext;
    }

    public TenantContext currentTenant(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        Object cached = request.getAttribute(TENANT_CONTEXT_ATTRIBUTE);
        if (cached instanceof TenantContext tenantContext) {
            return tenantContext;
        }
        return resolve(request);
    }

    private Optional<TenantContext> findActiveTenant(String rawApiKey) {
        String apiKeyHash = apiKeyService.hash(rawApiKey);
        return jdbcTemplate.query("""
                select id, slug, display_name, api_key_hash
                from tenants
                where api_key_hash = ? and is_active = true
                limit 1
                """,
                (rs, rowNum) -> new TenantLookupRow(
                        TenantContext.api(
                                rs.getObject("id", UUID.class),
                                rs.getString("slug"),
                                rs.getString("display_name")),
                        rs.getString("api_key_hash")),
                apiKeyHash)
                .stream()
                .filter(row -> apiKeyService.matches(rawApiKey, row.apiKeyHash()))
                .map(TenantLookupRow::context)
                .findFirst();
    }

    private record TenantLookupRow(TenantContext context, String apiKeyHash) {
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
