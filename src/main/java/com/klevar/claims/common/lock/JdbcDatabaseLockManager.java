package com.klevar.claims.common.lock;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class JdbcDatabaseLockManager implements DatabaseLockManager {

    private static final String TRY_LOCK_SQL = "select pg_try_advisory_xact_lock(hashtextextended(?, 0))";

    private final JdbcTemplate jdbcTemplate;

    public JdbcDatabaseLockManager(JdbcTemplate jdbcTemplate) {
        if (jdbcTemplate == null) {
            throw new IllegalArgumentException("jdbcTemplate is required");
        }
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean tryAcquireTransactionLock(String lockName) {
        if (lockName == null || lockName.isBlank()) {
            throw new IllegalArgumentException("lockName is required");
        }
        Boolean acquired = jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class, lockName.strip());
        return Boolean.TRUE.equals(acquired);
    }
}
