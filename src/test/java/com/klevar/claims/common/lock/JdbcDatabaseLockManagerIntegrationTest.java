package com.klevar.claims.common.lock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class JdbcDatabaseLockManagerIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Test
    void acquiresTenantScopedTransactionLockAndBlocksOtherConnections() {
        DriverManagerDataSource primary = dataSource();
        DriverManagerDataSource competing = dataSource();
        JdbcDatabaseLockManager lockManager = new JdbcDatabaseLockManager(new JdbcTemplate(primary));
        JdbcDatabaseLockManager competingLockManager = new JdbcDatabaseLockManager(new JdbcTemplate(competing));
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(primary));

        Boolean competingBlocked = transaction.execute(status -> {
            assertThat(lockManager.tryAcquireTransactionLock("tenant-a:delivery-event-consumer")).isTrue();
            return competingLockManager.tryAcquireTransactionLock("tenant-a:delivery-event-consumer");
        });

        assertThat(competingBlocked).isFalse();
        assertThat(competingLockManager.tryAcquireTransactionLock("tenant-a:delivery-event-consumer"))
                .as("transaction-scoped lock is released after commit")
                .isTrue();
    }

    @Test
    void rejectsBlankLockNamesBecauseSharedJobsNeedStableLockKeys() {
        JdbcDatabaseLockManager lockManager = new JdbcDatabaseLockManager(new JdbcTemplate(dataSource()));

        assertThatThrownBy(() -> lockManager.tryAcquireTransactionLock(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lockName is required");
    }

    private DriverManagerDataSource dataSource() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUsername(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        return dataSource;
    }
}
