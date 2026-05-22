package com.klevar.claims.tenant;

import java.util.Optional;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class SessionTenantContextResolver {

    public static final String TENANT_ID_SESSION_ATTRIBUTE = "tenantId";
    public static final String USER_ID_SESSION_ATTRIBUTE = "userId";
    public static final String TENANT_CONTEXT_ATTRIBUTE = SessionTenantContextResolver.class.getName() + ".tenantContext";

    private final JdbcTemplate jdbcTemplate;

    public SessionTenantContextResolver(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    public TenantContext resolve(HttpServletRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        Object cached = request.getAttribute(TENANT_CONTEXT_ATTRIBUTE);
        if (cached instanceof TenantContext tenantContext) {
            return tenantContext;
        }
        HttpSession session = request.getSession(false);
        if (session == null) {
            throw new TenantAuthenticationException("Tenant session is required");
        }
        UUID tenantId = sessionUuid(session, TENANT_ID_SESSION_ATTRIBUTE);
        UUID userId = sessionUuid(session, USER_ID_SESSION_ATTRIBUTE);
        TenantContext tenantContext = findActiveTenantUser(tenantId, userId)
                .orElseThrow(() -> new TenantAuthorizationException("Session tenant or user is inactive"));
        request.setAttribute(TENANT_CONTEXT_ATTRIBUTE, tenantContext);
        return tenantContext;
    }

    private Optional<TenantContext> findActiveTenantUser(UUID tenantId, UUID userId) {
        return jdbcTemplate.query("""
                select t.id, t.slug, t.display_name
                from tenants t
                join tenant_users u on u.tenant_id = t.id
                where t.id = ? and u.id = ? and t.is_active = true and u.is_active = true
                """,
                (rs, rowNum) -> TenantContext.session(
                        rs.getObject("id", UUID.class),
                        rs.getString("slug"),
                        rs.getString("display_name")),
                tenantId,
                userId)
                .stream()
                .findFirst();
    }

    private static UUID sessionUuid(HttpSession session, String attributeName) {
        Object value = session.getAttribute(attributeName);
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String stringValue && hasText(stringValue)) {
            try {
                return UUID.fromString(stringValue);
            } catch (IllegalArgumentException ex) {
                throw new TenantAuthenticationException("Tenant session is required");
            }
        }
        throw new TenantAuthenticationException("Tenant session is required");
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
