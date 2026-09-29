package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisBackedPaymentIdempotencyAdapterTest {

    private static final Instant NOW = Instant.parse("2026-08-02T10:00:00Z");

    private final JdbcPaymentIdempotencyAdapter durableStore = mock(JdbcPaymentIdempotencyAdapter.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    private static final Logger ADAPTER_LOGGER =
            (Logger) LoggerFactory.getLogger(RedisBackedPaymentIdempotencyAdapter.class);

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private RedisBackedPaymentIdempotencyAdapter adapter;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        adapter = new RedisBackedPaymentIdempotencyAdapter(
                durableStore,
                redis,
                Clock.fixed(NOW, ZoneOffset.UTC),
                registry
        );
        logs.start();
        ADAPTER_LOGGER.addAppender(logs);
    }

    @AfterEach
    void clearSynchronization() {
        ADAPTER_LOGGER.detachAppender(logs);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void shouldReturnHotCacheResultWithoutDatabaseRead() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        String json = cachedJson(record);
        when(values.get(cacheKey("tpp-1", "key-1"))).thenReturn(json);

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);
        verify(durableStore, never()).find(anyString(), anyString(), any());
        assertThat(requests("hit")).isOne();
        assertThat(requests("miss")).isZero();
    }

    @Test
    void shouldFallBackToDatabaseAndWarmCacheOnMiss() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        when(values.get(anyString())).thenReturn(null);
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.of(record));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);
        verify(values).set(eq(cacheKey("tpp-1", "key-1")), anyString(), eq(Duration.ofSeconds(300)));
        assertThat(requests("miss")).isOne();
        assertThat(requests("hit")).isZero();
        assertThat(totalFallbacks()).isZero();
    }

    @Test
    void shouldFallBackToPostgresAndCountATimeoutWhenARedisReadTimesOut() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        when(values.get(anyString())).thenThrow(new QueryTimeoutException("Redis command timed out"));
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.of(record));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);

        assertThat(fallbacks("read", "timeout")).isOne();
        assertThat(requests("miss")).isOne();
        verify(redis, never()).delete(anyString());
        assertThat(warnings()).as("a Redis outage is paged through the counter, not a WARN per request").isEmpty();
    }

    @Test
    void shouldCountARedisErrorWhenARedisReadCannotConnect() {
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis unreachable"));
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());

        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();

        assertThat(fallbacks("read", "redis_error")).isOne();
        assertThat(fallbacks("read", "timeout")).isZero();
    }

    @Test
    void shouldEvictAndCountAnUnreadableEntryAndWarnAtMostOncePerMinute() {
        when(values.get(anyString())).thenReturn("{not-json");
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());

        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();
        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();

        assertThat(fallbacks("read", "deserialization")).isEqualTo(2.0);
        verify(redis, times(2)).delete(cacheKey("tpp-1", "key-1"));
        assertThat(warnings()).hasSize(1);
        assertThat(warnings().getFirst().getFormattedMessage())
                .doesNotContain("not-json")
                .doesNotContain(cacheKey("tpp-1", "key-1"));
    }

    @Test
    void shouldCountAFailedEvictionOfAForeignEntry() {
        String foreignJson = cachedJson(record("key-1", "tpp-other"));
        when(values.get(anyString())).thenReturn(foreignJson);
        when(redis.delete(anyString())).thenThrow(new QueryTimeoutException("Redis command timed out"));
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());

        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();

        assertThat(fallbacks("evict", "timeout")).isOne();
    }

    @Test
    void shouldExposeEveryReachableFallbackSeriesAtZeroBeforeTheFirstFailure() {
        assertThat(fallbacks("read", "timeout")).isZero();
        assertThat(fallbacks("read", "redis_error")).isZero();
        assertThat(fallbacks("read", "deserialization")).isZero();
        assertThat(fallbacks("write", "timeout")).isZero();
        assertThat(fallbacks("write", "redis_error")).isZero();
        assertThat(fallbacks("write", "serialization")).isZero();
        assertThat(fallbacks("evict", "timeout")).isZero();
        assertThat(fallbacks("evict", "redis_error")).isZero();
        assertThat(requests("hit")).isZero();
        assertThat(requests("miss")).isZero();
    }

    @Test
    void shouldRemoveExpiredCacheEntry() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        String json = cachedJson(record);
        when(values.get(anyString())).thenReturn(json);
        Instant afterExpiry = record.expiresAt().plusSeconds(1);

        assertThat(adapter.find("key-1", "tpp-1", afterExpiry)).isEmpty();
        verify(redis).delete(cacheKey("tpp-1", "key-1"));
        verify(durableStore).find("key-1", "tpp-1", afterExpiry);
    }

    @Test
    void shouldKeepDurableSaveAndLockWhenCacheWriteFails() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        doThrow(new RedisConnectionFailureException("Redis unreachable"))
                .when(values).set(anyString(), anyString(), any());

        adapter.acquireProcessingLock("key-1", "tpp-1");
        adapter.save(record);

        verify(durableStore).acquireProcessingLock("key-1", "tpp-1");
        verify(durableStore).save(record);
        assertThat(fallbacks("write", "redis_error")).isOne();
    }

    @Test
    void shouldDeferCacheWriteUntilAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();
        IdempotencyRecord record = record("key-1", "tpp-1");

        adapter.save(record);

        verify(durableStore).save(record);
        verify(values, never()).set(anyString(), anyString(), any());

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        verify(values, times(1)).set(eq(cacheKey("tpp-1", "key-1")), anyString(), any());
    }

    @Test
    void shouldNotCacheWhenTransactionRollsBack() {
        TransactionSynchronizationManager.initSynchronization();

        adapter.save(record("key-1", "tpp-1"));
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(synchronization -> synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(values, never()).set(anyString(), anyString(), any());
    }

    @Test
    void shouldTreatCachedRecordForAnotherScopeAsMissAndEvict() {
        IdempotencyRecord ownRecord = record("key-1", "tpp-1");
        String foreignJson = cachedJson(record("key-1", "tpp-other"));
        when(values.get(anyString())).thenReturn(foreignJson);
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.of(ownRecord));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(ownRecord);
        verify(redis).delete(cacheKey("tpp-1", "key-1"));
        verify(durableStore).find("key-1", "tpp-1", NOW);
    }

    @Test
    void shouldTreatUnknownDtoVersionAsMiss() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        String futureFormat = cachedJson(record).replace("\"v\":2", "\"v\":3");
        assertThat(futureFormat).contains("\"v\":3");
        when(values.get(anyString())).thenReturn(futureFormat);
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());

        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();
        verify(durableStore).find("key-1", "tpp-1", NOW);
    }

    @Test
    void shouldDeriveDistinctKeysForAmbiguousColonSplits() {
        ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

        adapter.save(record("c", "a:b"));
        adapter.save(record("b:c", "a"));

        verify(values, times(2)).set(keys.capture(), anyString(), any());
        assertThat(keys.getAllValues().get(0)).isNotEqualTo(keys.getAllValues().get(1));
    }

    @Test
    void shouldUseVersionedHashedKeyWithoutRawIdentifiers() {
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);

        adapter.save(record("key-1", "tpp-1"));

        verify(values).set(key.capture(), anyString(), any());
        assertThat(key.getValue())
                .isEqualTo("opf:idempotency:v2:" + new IdempotencyScope("tpp-1", "key-1").sha256Hex())
                .doesNotContain("tpp-1", "key-1");
    }

    /** Produces the cached value through the adapter's own write path. */
    private String cachedJson(IdempotencyRecord record) {
        ValueOperations<String, String> capturingValues = mockValues();
        StringRedisTemplate capturingRedis = mock(StringRedisTemplate.class);
        when(capturingRedis.opsForValue()).thenReturn(capturingValues);
        new RedisBackedPaymentIdempotencyAdapter(
                mock(JdbcPaymentIdempotencyAdapter.class), capturingRedis, Clock.fixed(NOW, ZoneOffset.UTC),
                new SimpleMeterRegistry()
        ).save(record);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(capturingValues).set(anyString(), json.capture(), any());
        return json.getValue();
    }

    private double fallbacks(String operation, String reason) {
        return registry.get(RedisBackedPaymentIdempotencyAdapter.FALLBACK_METRIC)
                .tags("cache", "idempotency", "operation", operation, "reason", reason)
                .counter().count();
    }

    private double totalFallbacks() {
        return registry.get(RedisBackedPaymentIdempotencyAdapter.FALLBACK_METRIC).counters().stream()
                .mapToDouble(Counter::count)
                .sum();
    }

    private double requests(String result) {
        return registry.get(RedisBackedPaymentIdempotencyAdapter.REQUEST_METRIC)
                .tags("cache", "idempotency", "result", result)
                .counter().count();
    }

    private List<ILoggingEvent> warnings() {
        return logs.list.stream().filter(event -> event.getLevel() == Level.WARN).toList();
    }

    @SuppressWarnings("unchecked")
    private static ValueOperations<String, String> mockValues() {
        return mock(ValueOperations.class);
    }

    private static String cacheKey(String tppId, String idempotencyKey) {
        return "opf:idempotency:v2:" + new IdempotencyScope(tppId, idempotencyKey).sha256Hex();
    }

    private static IdempotencyRecord record(String idempotencyKey, String tppId) {
        return new IdempotencyRecord(
                idempotencyKey,
                tppId,
                "hash-1",
                new PaymentResult(
                        "PAY-1",
                        "CONSENT-1",
                        PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                        "CORR-1",
                        NOW,
                        false
                ),
                NOW,
                NOW.plusSeconds(300)
        );
    }
}
