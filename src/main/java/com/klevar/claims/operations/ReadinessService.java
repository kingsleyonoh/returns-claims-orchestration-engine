package com.klevar.claims.operations;

import java.sql.Connection;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Service;

@Service
public class ReadinessService {

    private final DataSource dataSource;
    private final RedisConnectionFactory redisConnectionFactory;

    public ReadinessService(DataSource dataSource, RedisConnectionFactory redisConnectionFactory) {
        if (dataSource == null || redisConnectionFactory == null) {
            throw new IllegalArgumentException("dataSource and redisConnectionFactory are required");
        }
        this.dataSource = dataSource;
        this.redisConnectionFactory = redisConnectionFactory;
    }

    public ReadinessResponse check() {
        String postgres = checkPostgres();
        String redis = checkRedis();
        String status = "UP".equals(postgres) && "UP".equals(redis) ? "UP" : "DOWN";
        return new ReadinessResponse(status, Map.of("postgres", postgres, "redis", redis));
    }

    private String checkPostgres() {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(2) ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    private String checkRedis() {
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            String pong = connection.ping();
            return "PONG".equalsIgnoreCase(pong) ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    public record ReadinessResponse(String status, Map<String, String> checks) {
    }
}
