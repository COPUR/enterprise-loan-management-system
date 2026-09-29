package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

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
            .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
            .withBean(Clock.class, Clock::systemUTC)
            .withUserConfiguration(RedisBackedPaymentIdempotencyAdapter.class);

    @Test
    void shouldStartWithTheDocumentedCacheEnabledConfiguration() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(RedisBackedPaymentIdempotencyAdapter.class);
        });
    }
}
