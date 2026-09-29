package com.enterprise.openfinance.businessfinancialdata.infrastructure.config;

import io.lettuce.core.TimeoutOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Keeps the two Redis budgets of the read cache apart (HLD 15.3 "bounded timeout and fall back", 20, HLD ADR-007).
 * <ul>
 *     <li>Connection budget, {@code spring.data.redis.timeout}: Lettuce uses it as the RedisURI timeout and arms it when
 *     the channel registers, before the TCP connect, so it bounds the whole connection initialization (DNS, TCP, TLS,
 *     HELLO/AUTH) and Spring's wait for a reply. It must cover {@code spring.data.redis.connect-timeout}, which it would
 *     otherwise shadow.</li>
 *     <li>Command budget, {@code openfinance.businessfinancialdata.cache.command-timeout}: every command is bounded by
 *     {@link TimeoutOptions}; a slower command fails with a timeout and the cache adapter answers a miss.</li>
 * </ul>
 * The customizer runs after Spring Boot has applied the socket, SSL and default timeout options, and replaces only the
 * timeout options. An inconsistent pair of budgets fails startup instead of silently bounding the handshake by the
 * command budget.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CorporateCacheProperties.class)
public class CorporateRedisClientConfiguration {

    static final String COMMAND_TIMEOUT_PROPERTY = "openfinance.businessfinancialdata.cache.command-timeout";

    @Bean
    LettuceClientOptionsBuilderCustomizer corporateRedisCommandBudget(CorporateCacheProperties cacheProperties,
                                                               ObjectProvider<DataRedisProperties> redisProperties) {
        return builder -> {
            Duration commandTimeout = cacheProperties.getCommandTimeout();
            requireConsistentBudgets(commandTimeout, redisProperties.getIfAvailable());
            builder.timeoutOptions(TimeoutOptions.enabled(commandTimeout));
        };
    }

    static void requireConsistentBudgets(Duration commandTimeout, DataRedisProperties redisProperties) {
        if (commandTimeout == null || commandTimeout.isZero() || commandTimeout.isNegative()) {
            throw new IllegalStateException(COMMAND_TIMEOUT_PROPERTY + " must be a positive duration");
        }
        if (redisProperties == null || redisProperties.getTimeout() == null) {
            return;
        }
        Duration connectionBudget = redisProperties.getTimeout();
        Duration connectTimeout = redisProperties.getConnectTimeout();
        if (connectTimeout != null && connectionBudget.compareTo(connectTimeout) < 0) {
            throw new IllegalStateException("spring.data.redis.timeout bounds the whole Redis connection initialization"
                    + " and must not be shorter than spring.data.redis.connect-timeout");
        }
        if (connectionBudget.compareTo(commandTimeout) < 0) {
            throw new IllegalStateException("spring.data.redis.timeout also bounds the wait for a Redis reply and must"
                    + " not be shorter than " + COMMAND_TIMEOUT_PROPERTY);
        }
    }
}
