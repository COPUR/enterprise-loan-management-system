package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisCorporateTransactionEtagCacheTest {

    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final String SIGNATURE = "CONS-TRSY-001|TPP-001|ACC-M-001|null|null|1|20";

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();

    private final Logger cacheLogger = (Logger) LoggerFactory.getLogger(RedisCorporateTransactionEtagCache.class);
    private final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    private Level originalLevel;

    @BeforeEach
    void attachLogCapture() {
        originalLevel = cacheLogger.getLevel();
        logEvents.start();
        cacheLogger.addAppender(logEvents);
    }

    @AfterEach
    void detachLogCapture() {
        cacheLogger.detachAppender(logEvents);
        logEvents.stop();
        cacheLogger.setLevel(originalLevel);
    }

    @Test
    void shouldStoreAndRetrieveEtag() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        RedisCorporateTransactionEtagCache cache = cache();
        cache.put("signature-1", "\"etag-1\"");

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(keyCaptor.capture(), org.mockito.ArgumentMatchers.eq("\"etag-1\""), org.mockito.ArgumentMatchers.eq(Duration.ofSeconds(45)));

        when(valueOperations.get(keyCaptor.getValue())).thenReturn("\"etag-1\"");
        assertThat(cache.get("signature-1")).contains("\"etag-1\"");
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void putDoesNotThrowWhenRedisFails() {
        cacheLogger.setLevel(Level.DEBUG);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("host:6379 simulated"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));

        RedisCorporateTransactionEtagCache cache = cache();

        assertThatCode(() -> cache.put(SIGNATURE, "\"etag-1\"")).doesNotThrowAnyException();
        assertThat(fallbackCount("write", "redis_error")).isEqualTo(1.0);
        assertThat(logEvents.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
            assertThat(event.getFormattedMessage()).contains("cache=etag", "errorType=RedisConnectionFailureException");
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).doesNotContain("host:6379", "simulated", "CONS-TRSY-001", "etag-1");
            assertThat(Arrays.toString(event.getArgumentArray())).doesNotContain("host:6379", "CONS-TRSY-001", "etag-1");
        });
    }

    @Test
    void getReturnsEmptyWhenRedisFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenThrow(new QueryTimeoutException("simulated"));

        assertThat(cache().get(SIGNATURE)).isEmpty();
        assertThat(fallbackCount("read", "timeout")).isEqualTo(1.0);
    }

    private RedisCorporateTransactionEtagCache cache() {
        CorporateCacheProperties properties = new CorporateCacheProperties();
        properties.setKeyPrefix("openfinance:businessfinancialdata");
        properties.setEtagTtl(Duration.ofSeconds(45));
        return new RedisCorporateTransactionEtagCache(redisTemplate, properties, registry);
    }

    private double fallbackCount(String operation, String reason) {
        return registry.get(FALLBACK_METRIC)
                .tags("cache", "etag", "operation", operation, "reason", reason)
                .counter()
                .count();
    }
}
