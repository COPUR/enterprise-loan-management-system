package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisBackedPaymentIdempotencyAdapterTest {

    private static final Instant NOW = Instant.parse("2026-08-02T10:00:00Z");

    private final JdbcPaymentIdempotencyAdapter durableStore = mock(JdbcPaymentIdempotencyAdapter.class);
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private RedisBackedPaymentIdempotencyAdapter adapter;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
        adapter = new RedisBackedPaymentIdempotencyAdapter(
                durableStore,
                redis,
                objectMapper,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldReturnHotCacheResultWithoutDatabaseRead() throws Exception {
        IdempotencyRecord record = record(NOW.plusSeconds(300));
        when(values.get(anyString())).thenReturn(objectMapper.writeValueAsString(record));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);
        verify(durableStore, never()).find(anyString(), anyString(), any());
    }

    @Test
    void shouldFallBackToDatabaseAndWarmCacheOnMiss() {
        IdempotencyRecord record = record(NOW.plusSeconds(300));
        when(values.get(anyString())).thenReturn(null);
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.of(record));

        assertThat(adapter.find("key-1", "tpp-1", NOW)).contains(record);
        verify(values).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void shouldFallBackWhenRedisFails() {
        when(values.get(anyString())).thenThrow(new IllegalStateException("redis unavailable"));
        when(durableStore.find("key-1", "tpp-1", NOW)).thenReturn(Optional.empty());
        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();
    }

    @Test
    void shouldRemoveExpiredCacheEntry() throws Exception {
        IdempotencyRecord expired = record(NOW.minusSeconds(1));
        when(values.get(anyString())).thenReturn(objectMapper.writeValueAsString(expired));
        assertThat(adapter.find("key-1", "tpp-1", NOW)).isEmpty();
        verify(redis).delete(anyString());
    }

    @Test
    void shouldKeepDurableSaveAndLockWhenCacheWriteFails() {
        IdempotencyRecord record = record(NOW.plusSeconds(300));
        doThrow(new IllegalStateException("redis unavailable"))
                .when(values).set(anyString(), anyString(), any(Duration.class));

        adapter.acquireProcessingLock("key-1", "tpp-1");
        adapter.save(record);

        verify(durableStore).acquireProcessingLock("key-1", "tpp-1");
        verify(durableStore).save(record);
    }

    private static IdempotencyRecord record(Instant expiresAt) {
        Instant createdAt = expiresAt.isAfter(NOW) ? NOW : NOW.minusSeconds(300);
        return new IdempotencyRecord(
                "key-1",
                "tpp-1",
                "hash-1",
                new PaymentResult(
                        "PAY-1",
                        "CONSENT-1",
                        PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                        "CORR-1",
                        createdAt,
                        false
                ),
                createdAt,
                expiresAt
        );
    }
}
