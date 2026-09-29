package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

    private RedisBackedPaymentIdempotencyAdapter adapter;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        adapter = new RedisBackedPaymentIdempotencyAdapter(
                durableStore,
                redis,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @AfterEach
    void clearSynchronization() {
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
    }

    @Test
    void shouldFallBackToDatabaseAndWarmCacheOnMiss() {
        IdempotencyRecord record = record("key-1", "tpp-1");
        when(values.get(anyString())).thenReturn(null);
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.of(record));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);
        verify(values).set(eq(cacheKey("tpp-1", "key-1")), anyString(), eq(Duration.ofSeconds(300)));
    }

    @Test
    void shouldFallBackWhenRedisFails() {
        when(values.get(anyString())).thenThrow(new IllegalStateException("redis unavailable"));
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());

        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();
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
        doThrow(new IllegalStateException("redis unavailable"))
                .when(values).set(anyString(), anyString(), any());

        adapter.acquireProcessingLock("key-1", "tpp-1");
        adapter.save(record);

        verify(durableStore).acquireProcessingLock("key-1", "tpp-1");
        verify(durableStore).save(record);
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
                mock(JdbcPaymentIdempotencyAdapter.class), capturingRedis, Clock.fixed(NOW, ZoneOffset.UTC)
        ).save(record);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(capturingValues).set(anyString(), json.capture(), any());
        return json.getValue();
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
