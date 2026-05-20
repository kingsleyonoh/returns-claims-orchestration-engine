package com.klevar.claims.integration;

import java.net.URI;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Configuration(proxyBeanMethods = false)
class DeliveryGatewayRedisConfiguration {

    @Bean(destroyMethod = "destroy")
    LettuceConnectionFactory deliveryGatewayRedisConnectionFactory(ClaimsRuntimeProperties properties) {
        URI uri = URI.create(properties.integrations().deliveryGateway().redisUrl());
        int port = uri.getPort() == -1 ? 6379 : uri.getPort();
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(uri.getHost(), port);
        if (uri.getUserInfo() != null) {
            applyUserInfo(configuration, uri.getUserInfo());
        }
        if (uri.getPath() != null && uri.getPath().length() > 1) {
            configuration.setDatabase(Integer.parseInt(uri.getPath().substring(1)));
        }
        if ("rediss".equalsIgnoreCase(uri.getScheme())) {
            return new LettuceConnectionFactory(configuration,
                    LettuceClientConfiguration.builder().useSsl().build());
        }
        return new LettuceConnectionFactory(configuration);
    }

    @Bean
    StringRedisTemplate deliveryGatewayRedisTemplate(
            @Qualifier("deliveryGatewayRedisConnectionFactory") LettuceConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    private void applyUserInfo(RedisStandaloneConfiguration configuration, String userInfo) {
        String[] parts = userInfo.split(":", 2);
        if (parts.length == 2) {
            if (!parts[0].isBlank()) {
                configuration.setUsername(parts[0]);
            }
            configuration.setPassword(RedisPassword.of(parts[1]));
            return;
        }
        configuration.setPassword(RedisPassword.of(userInfo));
    }
}
