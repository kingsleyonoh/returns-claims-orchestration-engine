package com.klevar.claims.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class TestcontainersPostgresRedisIntegrationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("returns_claims_test")
            .withUsername("returns_claims")
            .withPassword("placeholder");

    @Container
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Test
    void postgresFixtureScopesTenantRowsToTheRequestedTenant() throws Exception {
        var tenants = TwoTenantFixture.distinctTenants();

        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            try (var statement = connection.createStatement()) {
                statement.execute("create table tenant_fixture_records (tenant_id uuid not null, display_name text not null)");
            }

            try (var insert = connection.prepareStatement(
                    "insert into tenant_fixture_records (tenant_id, display_name) values (?, ?), (?, ?)")) {
                insert.setObject(1, tenants.tenantA().id());
                insert.setString(2, tenants.tenantA().displayName());
                insert.setObject(3, tenants.tenantB().id());
                insert.setString(4, tenants.tenantB().displayName());
                insert.executeUpdate();
            }

            try (var select = connection.prepareStatement(
                    "select display_name from tenant_fixture_records where tenant_id = ? order by display_name")) {
                select.setObject(1, tenants.tenantA().id());

                try (var results = select.executeQuery()) {
                    assertThat(results.next()).isTrue();
                    assertThat(results.getString("display_name")).isEqualTo(tenants.tenantA().displayName());
                    assertThat(results.next()).as("tenant A query must not see tenant B rows").isFalse();
                }
            }
        }
    }

    @Test
    void redisFixtureKeepsTenantKeysSeparatedByPrefix() {
        var tenants = TwoTenantFixture.distinctTenants();
        var configuration = new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
        var factory = new LettuceConnectionFactory(configuration);
        factory.afterPropertiesSet();

        try (var connection = factory.getConnection()) {
            connection.stringCommands().set(
                    tenants.tenantA().redisKey("shipment-count").getBytes(), "1".getBytes());
            connection.stringCommands().set(
                    tenants.tenantB().redisKey("shipment-count").getBytes(), "7".getBytes());

            byte[] value = connection.stringCommands().get(tenants.tenantA().redisKey("shipment-count").getBytes());

            assertThat(new String(value)).isEqualTo("1");
            assertThat(new String(value)).isNotEqualTo("7");
        } finally {
            factory.destroy();
        }
    }
}
