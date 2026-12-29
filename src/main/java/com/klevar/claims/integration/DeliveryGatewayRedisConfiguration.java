package com.klevar.claims.integration;

import java.net.URI;
import java.time.Duration;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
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

    static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(5);
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration SHUTDOWN_TIMEOUT = Duration.ofMillis(500);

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
        ClientOptions clientOptions = ClientOptions.builder()
                .socketOptions(SocketOptions.builder().connectTimeout(CONNECT_TIMEOUT).build())
                .build();
        LettuceClientConfiguration.LettuceClientConfigurationBuilder clientBuilder = LettuceClientConfiguration.builder()
                .commandTimeout(COMMAND_TIMEOUT)
                .shutdownTimeout(SHUTDOWN_TIMEOUT)
                .clientOptions(clientOptions);
        if ("rediss".equalsIgnoreCase(uri.getScheme())) {
            clientBuilder.useSsl();
        }
        return new LettuceConnectionFactory(configuration, clientBuilder.build());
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
