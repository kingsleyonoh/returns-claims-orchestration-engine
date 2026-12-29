package com.klevar.claims.tenant;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.klevar.claims.common.api.TenantResourceConflictException;
import com.klevar.claims.common.api.TenantResourceNotFoundException;
import com.klevar.claims.common.tenant.TenantContext;

@Service
public class TenantUserService {

    private static final Set<String> ROLES = Set.of("admin", "manager", "agent", "viewer");
    static final int DEFAULT_LIST_LIMIT = 500;

    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public TenantUserService(JdbcTemplate jdbcTemplate, Clock clock) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public List<TenantUser> list(TenantContext tenantContext) {
        requireTenant(tenantContext);
        return jdbcTemplate.query("""
                select id, email, display_name, role, is_active, created_at, updated_at
                from tenant_users
                where tenant_id = ?
                order by created_at asc, email asc
                limit ?
                """, (rs, rowNum) -> new TenantUser(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("display_name"),
                        rs.getString("role"),
                        rs.getBoolean("is_active"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(), DEFAULT_LIST_LIMIT);
    }

    @Transactional
    public TenantUser create(TenantContext tenantContext, CreateTenantUserCommand command) {
        requireTenant(tenantContext);
        UserValues values = UserValues.from(command.email(), command.displayName(), command.role());
        Instant now = Instant.now(clock);
        try {
            UUID id = jdbcTemplate.queryForObject("""
                    insert into tenant_users (
                        tenant_id, email, display_name, role, password_hash, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?)
                    returning id
                    """, UUID.class,
                    tenantContext.tenantId(),
                    values.email(),
                    values.displayName(),
                    values.role(),
                    command.passwordHash(),
                    Timestamp.from(now),
                    Timestamp.from(now));
            return get(tenantContext, id);
        } catch (DuplicateKeyException ex) {
            throw new TenantResourceConflictException("User email already exists for tenant");
        }
    }

    @Transactional
    public TenantUser patch(TenantContext tenantContext, UUID userId, PatchTenantUserCommand command) {
        requireTenant(tenantContext);
        if (userId == null) {
            throw new IllegalArgumentException("userId is required");
        }
        TenantUser existing = get(tenantContext, userId);
        String displayName = command.displayName() == null ? existing.displayName() : requireText(command.displayName(), "displayName");
        String role = command.role() == null ? existing.role() : normalizeRole(command.role());
        boolean active = command.active() == null ? existing.active() : command.active();
        int updated = jdbcTemplate.update("""
                update tenant_users
                set display_name = ?, role = ?, is_active = ?, updated_at = ?
                where tenant_id = ? and id = ?
                """,
                displayName,
                role,
                active,
                Timestamp.from(Instant.now(clock)),
                tenantContext.tenantId(),
                userId);
        if (updated != 1) {
            throw new TenantResourceNotFoundException("User was not found for tenant");
        }
        return get(tenantContext, userId);
    }

    private TenantUser get(TenantContext tenantContext, UUID userId) {
        return jdbcTemplate.query("""
                select id, email, display_name, role, is_active, created_at, updated_at
                from tenant_users
                where tenant_id = ? and id = ?
                """, (rs, rowNum) -> new TenantUser(
                        rs.getObject("id", UUID.class),
                        rs.getString("email"),
                        rs.getString("display_name"),
                        rs.getString("role"),
                        rs.getBoolean("is_active"),
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("updated_at").toInstant()),
                tenantContext.tenantId(),
                userId)
                .stream()
                .findFirst()
                .orElseThrow(() -> new TenantResourceNotFoundException("User was not found for tenant"));
    }

    private static void requireTenant(TenantContext tenantContext) {
        if (tenantContext == null) {
            throw new IllegalArgumentException("tenantContext is required");
        }
    }

    private static String normalizeEmail(String email) {
        return requireText(email, "email").toLowerCase(Locale.ROOT);
    }

    private static String normalizeRole(String role) {
        String normalized = requireText(role, "role").toLowerCase(Locale.ROOT);
        if (!ROLES.contains(normalized)) {
            throw new IllegalArgumentException("role must be one of admin, manager, agent, viewer");
        }
        return normalized;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    public record CreateTenantUserCommand(String email, String displayName, String role, String passwordHash) {
    }

    public record PatchTenantUserCommand(String displayName, String role, Boolean active) {
    }

    public record TenantUser(
            UUID id,
            String email,
            String displayName,
            String role,
            boolean active,
            Instant createdAt,
            Instant updatedAt) {
    }

    private record UserValues(String email, String displayName, String role) {
        static UserValues from(String email, String displayName, String role) {
            return new UserValues(normalizeEmail(email), requireText(displayName, "displayName"), normalizeRole(role));
        }
    }
}
