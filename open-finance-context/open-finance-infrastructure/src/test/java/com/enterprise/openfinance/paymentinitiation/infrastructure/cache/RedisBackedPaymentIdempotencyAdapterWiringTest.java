package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The documented provider configuration enables the Redis idempotency cache. Spring Boot 4 only
 * auto-configures a Jackson 3 mapper, so the adapter must start without a Jackson 2 ObjectMapper
 * bean.
 */
@Tag("unit")
class RedisBackedPaymentIdempotencyAdapterWiringTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
            .withPropertyValues(
                    "open-finance.persistence.mode=jpa",
                    "open-finance.cache.idempotency-enabled=true"
            )
            .withBean(JdbcPaymentIdempotencyAdapter.class, () -> mock(JdbcPaymentIdempotencyAdapter.class))
            .withBean(StringRedisTemplate.class, RedisBackedPaymentIdempotencyAdapterWiringTest::timingOutRedis)
            .withBean(MeterRegistry.class, SimpleMeterRegistry::new)
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(RedisBackedPaymentIdempotencyAdapter.class);

    /**
     * HLD 15.3 and 21.3: a provider Redis timeout falls back to PostgreSQL and must be visible to the
     * Redis fallback-surge alert through the shared openfinance_cache_fallback_total counter.
     */
    @Test
    void shouldExposeAProviderRedisTimeoutThroughTheSharedFallbackCounter() {
        contextRunner.run(context -> {
            context.getBean(RedisBackedPaymentIdempotencyAdapter.class)
                    .find("key-1", "tpp-1", Instant.parse("2026-08-02T10:00:00Z"));

            assertThat(context.getBean(MeterRegistry.class).get("openfinance_cache_fallback_total")
                    .tags("cache", "idempotency", "operation", "read", "reason", "timeout")
                    .counter().count()).isOne();
        });
    }

    @SuppressWarnings("unchecked")
    private static StringRedisTemplate timingOutRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenThrow(new QueryTimeoutException("Redis command timed out"));
        return redis;
    }

    @Test
    void shouldStartWithTheDocumentedCacheEnabledConfiguration() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedisBackedPaymentIdempotencyAdapter.class);
        });
    }
}
