package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporatePagedResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateTransactionSnapshot;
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
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisCorporateTransactionEtagCacheTest {

    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final String SIGNATURE = "CONS-TRSY-001|TPP-001|ACC-M-001|null|null|1|20";
    private static final String TRANSACTIONS_KEY = "transactions:CONS-TRSY-001:ACC-M-001:null:null:1:20";
    private static final Instant NOW = Instant.parse("2026-02-10T10:00:00Z");

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();
    /** Shared by the ETag cache and the page cache adapter, as the Spring context shares its single instance. */
    private final UnservedReadMarker unservedReads = new UnservedReadMarker();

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

    /**
     * The request flow of {@code GET /transactions} while Redis stalls: the page read times out, then the page write
     * and the ETag write are both skipped, so the request pays one bounded command timeout (HLD 15.3, HLD ADR-007).
     */
    @Test
    void shouldSkipTheEtagWriteThatFollowsATransactionsReadRedisCouldNotServe() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenThrow(new QueryTimeoutException("simulated"));
        RedisCorporateCacheAdapter pageCache = pageCache();
        RedisCorporateTransactionEtagCache cache = cache();

        assertThat(pageCache.getTransactions(TRANSACTIONS_KEY, NOW)).isEmpty();
        pageCache.putTransactions(TRANSACTIONS_KEY, emptyPage(), NOW.plusSeconds(30));
        cache.put(SIGNATURE, "\"etag-1\"");

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(registry.find(FALLBACK_METRIC).tag("reason", "timeout").counters())
                .singleElement()
                .satisfies(counter -> {
                    assertThat(counter.getId().getTag("cache")).isEqualTo("transactions");
                    assertThat(counter.count()).isEqualTo(1.0);
                });
    }

    @Test
    void shouldWriteTheEtagWhenTheTransactionsReadWasServed() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null);
        RedisCorporateCacheAdapter pageCache = pageCache();
        RedisCorporateTransactionEtagCache cache = cache();

        assertThat(pageCache.getTransactions(TRANSACTIONS_KEY, NOW)).isEmpty();
        pageCache.putTransactions(TRANSACTIONS_KEY, emptyPage(), NOW.plusSeconds(30));
        cache.put(SIGNATURE, "\"etag-1\"");

        verify(valueOperations).set(eq("openfinance:businessfinancialdata:etag:" + SIGNATURE), eq("\"etag-1\""),
                eq(Duration.ofSeconds(45)));
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldWriteTheEtagOnceALaterReadIsServedAgain() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString()))
                .thenThrow(new RedisConnectionFailureException("simulated outage"))
                .thenReturn(null);
        RedisCorporateCacheAdapter pageCache = pageCache();
        RedisCorporateTransactionEtagCache cache = cache();

        pageCache.getTransactions(TRANSACTIONS_KEY, NOW);
        cache.put(SIGNATURE, "\"etag-1\"");
        pageCache.getTransactions(TRANSACTIONS_KEY, NOW);
        cache.put(SIGNATURE, "\"etag-2\"");

        verify(valueOperations, never()).set(anyString(), eq("\"etag-1\""), any(Duration.class));
        verify(valueOperations).set(anyString(), eq("\"etag-2\""), any(Duration.class));
    }

    @Test
    void shouldSkipTheEtagWriteThatFollowsItsOwnReadRedisCouldNotServe() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenThrow(new QueryTimeoutException("simulated"));
        RedisCorporateTransactionEtagCache cache = cache();

        assertThat(cache.get(SIGNATURE)).isEmpty();
        cache.put(SIGNATURE, "\"etag-1\"");

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("read", "timeout")).isEqualTo(1.0);
    }

    private RedisCorporateTransactionEtagCache cache() {
        return new RedisCorporateTransactionEtagCache(redisTemplate, properties(), registry, unservedReads);
    }

    private RedisCorporateCacheAdapter pageCache() {
        return new RedisCorporateCacheAdapter(redisTemplate, JsonMapper.builder().findAndAddModules().build(),
                properties(), Clock.fixed(NOW, ZoneOffset.UTC), registry, unservedReads);
    }

    private static CorporateCacheProperties properties() {
        CorporateCacheProperties properties = new CorporateCacheProperties();
        properties.setKeyPrefix("openfinance:businessfinancialdata");
        properties.setEtagTtl(Duration.ofSeconds(45));
        return properties;
    }

    private static CorporatePagedResult<CorporateTransactionSnapshot> emptyPage() {
        return new CorporatePagedResult<>(List.of(), 1, 20, 0, false);
    }

    private double fallbackCount(String operation, String reason) {
        return registry.get(FALLBACK_METRIC)
                .tags("cache", "etag", "operation", operation, "reason", reason)
                .counter()
                .count();
    }
}
