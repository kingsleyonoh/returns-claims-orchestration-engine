package com.klevar.claims.tenant;

import java.util.Set;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.klevar.claims.common.tenant.TenantContext;

@Service
public class SessionUserAuthorizationService {

    private static final Set<String> ADMIN_ROLES = Set.of("admin");

    private final SessionTenantContextResolver resolver;
    private final JdbcTemplate jdbcTemplate;

    public SessionUserAuthorizationService(SessionTenantContextResolver resolver, JdbcTemplate jdbcTemplate) {
        if (resolver == null || jdbcTemplate == null) {
            throw new IllegalArgumentException("resolver and jdbcTemplate are required");
        }
        this.resolver = resolver;
        this.jdbcTemplate = jdbcTemplate;
    }

    public void requireAdmin(HttpServletRequest request) {
        TenantContext tenantContext = resolver.resolve(request);
        UUID userId = currentUserId(request);
        String role = jdbcTemplate.query("""
                select role
                from tenant_users
                where tenant_id = ? and id = ? and is_active = true
                """,
                (rs, rowNum) -> rs.getString("role"),
                tenantContext.tenantId(),
                userId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantAuthorizationException("Session user is inactive"));
        if (!ADMIN_ROLES.contains(role)) {
            throw new TenantAuthorizationException("Admin role is required");
        }
    }

    private static UUID currentUserId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            throw new TenantAuthenticationException("Tenant session is required");
        }
        Object value = session.getAttribute(SessionTenantContextResolver.USER_ID_SESSION_ATTRIBUTE);
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String stringValue && !stringValue.isBlank()) {
            try {
                return UUID.fromString(stringValue);
            } catch (IllegalArgumentException ex) {
                throw new TenantAuthenticationException("Tenant session is required");
            }
        }
        throw new TenantAuthenticationException("Tenant session is required");
    }
}
