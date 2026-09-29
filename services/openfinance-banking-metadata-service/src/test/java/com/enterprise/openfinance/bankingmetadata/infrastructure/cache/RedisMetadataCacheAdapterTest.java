package com.enterprise.openfinance.bankingmetadata.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.bankingmetadata.domain.model.AccountSchemeMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.GeoLocation;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataItemResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataListResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.PartyMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataQueryResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.TransactionMetadata;
import com.enterprise.openfinance.bankingmetadata.infrastructure.config.MetadataCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisMetadataCacheAdapterTest {

    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final String TRANSACTIONS_KEY = "test:metadata:transactions:consent:1";
    private static final String PARTIES_KEY = "test:metadata:parties:consent:1";
    private static final String ACCOUNT_KEY = "test:metadata:account:consent:1";
    private static final String STANDING_ORDERS_KEY = "test:metadata:standing-orders:consent:1";
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-02-10T12:00:00Z"), ZoneOffset.UTC);

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();

    private final Logger adapterLogger = (Logger) LoggerFactory.getLogger(RedisMetadataCacheAdapter.class);
    private final ListAppender<ILoggingEvent> logEvents = new ListAppender<>();
    private Level originalLevel;

    @BeforeEach
    void attachLogCapture() {
        originalLevel = adapterLogger.getLevel();
        logEvents.start();
        adapterLogger.addAppender(logEvents);
    }

    @AfterEach
    void detachLogCapture() {
        adapterLogger.detachAppender(logEvents);
        logEvents.stop();
        adapterLogger.setLevel(originalLevel);
    }

    @Test
    void shouldPutAndGetTransactionsFromRedis() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        ObjectMapper objectMapper = tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build();
        MetadataCacheProperties properties = new MetadataCacheProperties();
        properties.setKeyPrefix("test:metadata");

        RedisMetadataCacheAdapter adapter = new RedisMetadataCacheAdapter(
                redisTemplate,
                objectMapper,
                properties,
                FIXED_CLOCK,
                registry
        );

        MetadataQueryResult<TransactionMetadata> payload = new MetadataQueryResult<>(
                List.of(new TransactionMetadata(
                        "TX-1",
                        "ACC-1",
                        Instant.parse("2026-02-10T10:00:00Z"),
                        new BigDecimal("10.00"),
                        BigDecimal.ZERO,
                        "AED",
                        "Merchant A",
                        "5411",
                        new GeoLocation(25.2, 55.3),
                        null
                )),
                1,
                20,
                1,
                false
        );

        adapter.putTransactions("consent:1", payload, Instant.parse("2026-02-10T12:00:30Z"));

        verify(valueOperations).set(
                eq(TRANSACTIONS_KEY),
                startsWith("{"),
                eq(Duration.ofSeconds(30))
        );

        when(valueOperations.get(TRANSACTIONS_KEY))
                .thenReturn(objectMapper.writeValueAsString(payload));

        assertThat(adapter.getTransactions("consent:1", Instant.now(FIXED_CLOCK))).hasValue(payload);
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldSkipPutWhenExpiryIsInPast() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        RedisMetadataCacheAdapter adapter = new RedisMetadataCacheAdapter(
                redisTemplate,
                tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build(),
                new MetadataCacheProperties(),
                FIXED_CLOCK,
                registry
        );

        adapter.putAccount("consent:1", new MetadataItemResult<>(new AccountSchemeMetadata(
                "ACC-1",
                "IBAN",
                null
        ), false), Instant.parse("2026-02-10T11:59:59Z"));

        verify(valueOperations, never()).set(any(String.class), any(String.class), any(Duration.class));
    }

    @Test
    void shouldReturnEmptyWithoutEvictionWhenPayloadAbsent() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn(null);

        assertThat(adapter(FIXED_CLOCK).getTransactions("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldTreatMalformedTransactionsPayloadAsCacheMissAndEvictIt() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn("{not-json");

        assertThat(adapter(FIXED_CLOCK).getTransactions("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(TRANSACTIONS_KEY);
        assertThat(fallbackCount("transactions", "read", "deserialization")).isEqualTo(1.0);
    }

    @Test
    void shouldTreatLiteralNullPayloadAsCacheMissAndEvictIt() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNT_KEY)).thenReturn("null");

        assertThat(adapter(FIXED_CLOCK).getAccount("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNT_KEY);
        assertThat(fallbackCount("account", "read", "deserialization")).isEqualTo(1.0);
        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .asString()
                .contains("cache=account", "errorType=NullPayload");
    }

    @Test
    void shouldTreatRenamedFieldStandingOrdersPayloadAsCacheMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(STANDING_ORDERS_KEY))
                .thenReturn("{\"records\":[],\"page\":1,\"pageSize\":20,\"totalRecords\":0,\"cacheHit\":false}");

        assertThat(adapter(FIXED_CLOCK).getStandingOrders("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(STANDING_ORDERS_KEY);
    }

    @Test
    void shouldReportCacheMissEvenWhenEvictionFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(PARTIES_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("simulated outage"));

        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);

        assertThatCode(() -> assertThat(adapter.getParties("consent:1", Instant.now(FIXED_CLOCK))).isEmpty())
                .doesNotThrowAnyException();
        assertThat(fallbackCount("parties", "evict", "redis_error")).isEqualTo(1.0);
    }

    @Test
    void shouldNotWritePayloadValuesOrKeysToLogsWhenEntryIsUnreadable() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn("{\"items\":[{\"transactionId\":\"TX-1\",\"accountId\":\"ACC-1\","
                + "\"bookingDateTime\":\"2026-02-10T10:00:00Z\",\"amount\":\"12x-SECRET\",\"chargeAmount\":\"0\","
                + "\"currency\":\"AED\"}],\"page\":1,\"pageSize\":20,\"totalRecords\":1,\"cacheHit\":false}");

        assertThat(adapter(FIXED_CLOCK).getTransactions("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(warnings()).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).contains("cache=transactions");
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoEventLeaks("12x-SECRET", "consent:1", TRANSACTIONS_KEY);
    }

    @Test
    void shouldNotLeakKeyOrExceptionMessageOnDebugPath() {
        adapterLogger.setLevel(Level.DEBUG);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(PARTIES_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("host:6379 simulated"));

        assertThat(adapter(FIXED_CLOCK).getParties("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(logEvents.list)
                .filteredOn(event -> event.getLevel() == Level.DEBUG)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getFormattedMessage()).contains("cache=parties", "errorType=RedisConnectionFailureException");
                    assertThat(event.getThrowableProxy()).isNull();
                });
        assertNoEventLeaks("host:6379", "simulated", "consent:1", PARTIES_KEY);
    }

    @Test
    void shouldRateLimitUnreadableEntryWarnings() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn("{not-json");
        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);

        adapter.getTransactions("consent:1", Instant.now(FIXED_CLOCK));
        adapter.getTransactions("consent:1", Instant.now(FIXED_CLOCK));

        assertThat(fallbackCount("transactions", "read", "deserialization")).isEqualTo(2.0);
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void shouldLogUnreadableEntryWarningAgainOnceRateLimitWindowHasPassed() {
        MutableClock clock = new MutableClock(Instant.parse("2026-02-10T12:00:00Z"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn("{not-json");
        RedisMetadataCacheAdapter adapter = adapter(clock);

        adapter.getTransactions("consent:1", clock.instant());
        clock.advance(Duration.ofSeconds(59));
        adapter.getTransactions("consent:1", clock.instant());
        clock.advance(Duration.ofSeconds(1));
        adapter.getTransactions("consent:1", clock.instant());

        assertThat(fallbackCount("transactions", "read", "deserialization")).isEqualTo(3.0);
        assertThat(warnings()).hasSize(2);
    }

    @Test
    void shouldTreatRedisReadFailureAsCacheMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(PARTIES_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));

        assertThat(adapter(FIXED_CLOCK).getParties("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("parties", "read", "redis_error")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldTreatRedisTimeoutAsCacheMissWithTimeoutReason() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNT_KEY)).thenThrow(new QueryTimeoutException("simulated"));

        assertThat(adapter(FIXED_CLOCK).getAccount("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("account", "read", "timeout")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldSkipTheWriteThatFollowsAReadRedisCouldNotServe() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(PARTIES_KEY)).thenThrow(new QueryTimeoutException("simulated"));
        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);

        assertThat(adapter.getParties("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putParties("consent:1", new MetadataListResult<>(List.of(), false), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("parties", "read", "timeout")).isEqualTo(1.0);
        assertThat(registry.find(FALLBACK_METRIC).tag("operation", "write").counters()).isEmpty();
    }

    @Test
    void shouldSkipOnlyTheWriteForTheKeyWhoseReadFailed() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNT_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);
        MetadataListResult<PartyMetadata> parties = new MetadataListResult<>(List.of(), false);

        adapter.getAccount("consent:1", Instant.now(FIXED_CLOCK));
        adapter.putParties("consent:1", parties, Instant.now(FIXED_CLOCK).plusSeconds(30));
        adapter.putParties("consent:1", parties, Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations, times(2)).set(eq(PARTIES_KEY), anyString(), eq(Duration.ofSeconds(30)));
    }

    @Test
    void shouldNotCarryAFailedReadIntoTheNextRead() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(PARTIES_KEY))
                .thenThrow(new RedisConnectionFailureException("simulated outage"))
                .thenReturn(null);
        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);

        adapter.getParties("consent:1", Instant.now(FIXED_CLOCK));
        assertThat(adapter.getParties("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putParties("consent:1", new MetadataListResult<>(List.of(), false), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations).set(eq(PARTIES_KEY), anyString(), eq(Duration.ofSeconds(30)));
    }

    @Test
    void shouldSkipCacheWriteWhenRedisWriteFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("simulated outage"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        RedisMetadataCacheAdapter adapter = adapter(FIXED_CLOCK);
        MetadataListResult<PartyMetadata> parties = new MetadataListResult<>(List.of(), false);

        assertThatCode(() -> adapter.putParties("consent:1", parties, Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        assertThat(fallbackCount("parties", "write", "redis_error")).isEqualTo(1.0);
    }

    /**
     * The stubbed mapper is a fault-injection seam: the default Jackson 3 mapper serializes these records without
     * failing, so a serialization failure cannot be produced with real values.
     */
    @Test
    void shouldSkipCacheWriteWhenPayloadCannotBeSerialized() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(new SimulatedJacksonException());
        MetadataCacheProperties properties = new MetadataCacheProperties();
        properties.setKeyPrefix("test:metadata");
        RedisMetadataCacheAdapter adapter = new RedisMetadataCacheAdapter(redisTemplate, failingMapper, properties, FIXED_CLOCK, registry);
        MetadataItemResult<AccountSchemeMetadata> account =
                new MetadataItemResult<>(new AccountSchemeMetadata("ACC-1", "IBAN", null), false);

        assertThatCode(() -> adapter.putAccount("consent:1", account, Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("account", "write", "serialization")).isEqualTo(1.0);
    }

    private RedisMetadataCacheAdapter adapter(Clock clock) {
        MetadataCacheProperties properties = new MetadataCacheProperties();
        properties.setKeyPrefix("test:metadata");
        return new RedisMetadataCacheAdapter(
                redisTemplate,
                tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build(),
                properties,
                clock,
                registry
        );
    }

    private double fallbackCount(String cache, String operation, String reason) {
        return registry.get(FALLBACK_METRIC)
                .tags("cache", cache, "operation", operation, "reason", reason)
                .counter()
                .count();
    }

    private List<ILoggingEvent> warnings() {
        return logEvents.list.stream().filter(event -> event.getLevel() == Level.WARN).toList();
    }

    private void assertNoEventLeaks(String... forbidden) {
        assertThat(logEvents.list).allSatisfy(event -> {
            assertThat(event.getThrowableProxy()).isNull();
            assertThat(event.getFormattedMessage()).doesNotContain(forbidden);
            assertThat(Arrays.toString(event.getArgumentArray())).doesNotContain(forbidden);
        });
    }

    private static final class SimulatedJacksonException extends JacksonException {

        private SimulatedJacksonException() {
            super("simulated");
        }
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
