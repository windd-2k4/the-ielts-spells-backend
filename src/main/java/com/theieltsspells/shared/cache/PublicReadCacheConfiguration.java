package com.theieltsspells.shared.cache;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.public-read-cache.enabled", havingValue = "true")
public class PublicReadCacheConfiguration {
    @Bean
    LettuceConnectionFactory publicReadRedisConnectionFactory(PublicReadCacheProperties properties) {
        var server = new RedisStandaloneConfiguration(properties.getHost(), properties.getPort());
        if (!properties.getUsername().isBlank()) server.setUsername(properties.getUsername());
        if (!properties.getPassword().isBlank()) server.setPassword(properties.getPassword());
        var client = LettuceClientConfiguration.builder()
                .commandTimeout(properties.getTimeout())
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(properties.getTimeout()).build())
                        .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS).build());
        if (properties.isSsl()) client.useSsl();
        var factory = new LettuceConnectionFactory(server, client.build());
        factory.setEagerInitialization(false);
        return factory;
    }

    @Bean
    StringRedisTemplate publicReadRedisTemplate(LettuceConnectionFactory publicReadRedisConnectionFactory) {
        return new StringRedisTemplate(publicReadRedisConnectionFactory);
    }
}
