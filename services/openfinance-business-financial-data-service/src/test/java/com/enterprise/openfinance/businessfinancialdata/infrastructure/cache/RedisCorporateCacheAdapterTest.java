package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporatePagedResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateTransactionSnapshot;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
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
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisCorporateCacheAdapterTest {

    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final String ACCOUNTS_KEY = "openfinance:businessfinancialdata:accounts:key-1";
    private static final String BALANCES_KEY = "openfinance:businessfinancialdata:balances:key-1";
    private static final String TRANSACTIONS_KEY = "openfinance:businessfinancialdata:transactions:tx-key";
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-02-10T10:00:00Z"), ZoneOffset.UTC);

    private final MeterRegistry registry = new SimpleMeterRegistry();
    private final Logger adapterLogger = (Logger) LoggerFactory.getLogger(RedisCorporateCacheAdapter.class);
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
    void shouldWriteAndReadAccountsFromRedis() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        CorporateCacheProperties properties = properties();
        Clock clock = Clock.fixed(Instant.parse("2026-02-10T10:00:00Z"), ZoneOffset.UTC);
        RedisCorporateCacheAdapter adapter = new RedisCorporateCacheAdapter(
                redisTemplate, objectMapper(), properties, clock, registry, new UnservedReadMarker());

        CorporateAccountListResult payload = new CorporateAccountListResult(List.of(), false);
        adapter.putAccounts("key-1", payload, Instant.parse("2026-02-10T10:00:30Z"));

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> valueCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(keyCaptor.capture(), valueCaptor.capture(), ttlCaptor.capture());
        assertThat(keyCaptor.getValue()).isEqualTo("openfinance:businessfinancialdata:accounts:key-1");
        assertThat(ttlCaptor.getValue()).isEqualTo(Duration.ofSeconds(30));

        when(valueOperations.get("openfinance:businessfinancialdata:accounts:key-1")).thenReturn(valueCaptor.getValue());
        assertThat(adapter.getAccounts("key-1", Instant.now(clock))).contains(payload);
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldReturnEmptyWhenCachePayloadMissing() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null);

        RedisCorporateCacheAdapter adapter = new RedisCorporateCacheAdapter(
                redisTemplate,
                objectMapper(),
                properties(),
                Clock.systemUTC(),
                registry,
                new UnservedReadMarker()
        );

        assertThat(adapter.getAccounts("missing", Instant.now())).isEmpty();
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldRoundTripTransactionPage() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        CorporateCacheProperties properties = properties();
        Clock clock = Clock.fixed(Instant.parse("2026-02-10T10:00:00Z"), ZoneOffset.UTC);
        RedisCorporateCacheAdapter adapter = new RedisCorporateCacheAdapter(
                redisTemplate, objectMapper(), properties, clock, registry, new UnservedReadMarker());

        CorporatePagedResult<CorporateTransactionSnapshot> payload = new CorporatePagedResult<>(
                List.of(new CorporateTransactionSnapshot(
                        "TX-001",
                        "ACC-001",
                        new BigDecimal("10.00"),
                        "AED",
                        Instant.parse("2026-02-10T09:00:00Z"),
                        "BOOK",
                        null,
                        "desc"
                )),
                1,
                20,
                1,
                false
        );
        adapter.putTransactions("tx-key", payload, Instant.parse("2026-02-10T10:00:30Z"));

        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> valueCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(keyCaptor.capture(), valueCaptor.capture(), org.mockito.ArgumentMatchers.any(Duration.class));
        when(valueOperations.get(keyCaptor.getValue())).thenReturn(valueCaptor.getValue());

        assertThat(adapter.getTransactions("tx-key", Instant.now(clock)))
                .isPresent()
                .get()
                .extracting(CorporatePagedResult::totalRecords)
                .isEqualTo(1L);
    }

    @Test
    void shouldTreatMalformedAccountsPayloadAsCacheMissAndEvictIt() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNTS_KEY);
        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(1.0);
    }

    @Test
    void shouldTreatLiteralNullPayloadAsCacheMissAndEvictIt() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("null");

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNTS_KEY);
        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(1.0);
        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .asString()
                .contains("cache=accounts", "errorType=NullPayload");
    }

    @Test
    void shouldTreatRenamedFieldBalancesPayloadAsCacheMiss() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(BALANCES_KEY)).thenReturn("{\"balanceList\":[],\"cacheHit\":false,\"masked\":false}");

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getBalances("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(BALANCES_KEY);
    }

    @Test
    void shouldReportCacheMissEvenWhenEvictionFails() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("simulated outage"));

        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);

        assertThatCode(() -> assertThat(adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty())
                .doesNotThrowAnyException();
        assertThat(fallbackCount("accounts", "evict", "redis_error")).isEqualTo(1.0);
    }

    @Test
    void shouldNotWritePayloadValuesOrKeysToLogsWhenEntryIsUnreadable() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenReturn("{\"items\":[{\"transactionId\":\"TX-001\",\"accountId\":\"ACC-001\","
                + "\"amount\":\"12x-SECRET\",\"currency\":\"AED\",\"bookingDateTime\":\"2026-02-10T09:00:00Z\","
                + "\"transactionCode\":\"BOOK\"}],\"page\":1,\"pageSize\":20,\"totalRecords\":1,\"cacheHit\":false}");

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getTransactions("tx-key", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(warnings()).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).contains("cache=transactions");
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoEventLeaks("12x-SECRET", "tx-key", TRANSACTIONS_KEY);
    }

    @Test
    void shouldNotLeakKeyOrExceptionMessageOnDebugPath() {
        adapterLogger.setLevel(Level.DEBUG);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("host:6379 simulated"));

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(logEvents.list)
                .filteredOn(event -> event.getLevel() == Level.DEBUG)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getFormattedMessage()).contains("cache=accounts", "errorType=RedisConnectionFailureException");
                    assertThat(event.getThrowableProxy()).isNull();
                });
        assertNoEventLeaks("host:6379", "simulated", "key-1", ACCOUNTS_KEY);
    }

    @Test
    void shouldRateLimitUnreadableEntryWarnings() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);

        adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK));
        adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK));

        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(2.0);
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void shouldLogUnreadableEntryWarningAgainOnceRateLimitWindowHasPassed() {
        MutableClock clock = new MutableClock(Instant.parse("2026-02-10T10:00:00Z"));
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, clock);

        adapter.getAccounts("key-1", clock.instant());
        clock.advance(Duration.ofSeconds(59));
        adapter.getAccounts("key-1", clock.instant());
        clock.advance(Duration.ofSeconds(1));
        adapter.getAccounts("key-1", clock.instant());

        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(3.0);
        assertThat(warnings()).hasSize(2);
    }

    @Test
    void shouldTreatRedisReadFailureAsCacheMiss() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("accounts", "read", "redis_error")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldTreatRedisTimeoutAsCacheMissWithTimeoutReason() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(TRANSACTIONS_KEY)).thenThrow(new QueryTimeoutException("simulated"));

        assertThat(adapter(redisTemplate, FIXED_CLOCK).getTransactions("tx-key", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("transactions", "read", "timeout")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldSkipTheWriteThatFollowsAReadRedisCouldNotServe() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new QueryTimeoutException("simulated"));
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);

        assertThat(adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putAccounts("key-1", new CorporateAccountListResult(List.of(), false), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("accounts", "read", "timeout")).isEqualTo(1.0);
        assertThat(registry.find(FALLBACK_METRIC).tag("operation", "write").counters()).isEmpty();
    }

    @Test
    void shouldSkipOnlyTheWriteForTheKeyWhoseReadFailed() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(BALANCES_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);
        CorporateAccountListResult accounts = new CorporateAccountListResult(List.of(), false);

        adapter.getBalances("key-1", Instant.now(FIXED_CLOCK));
        adapter.putAccounts("key-1", accounts, Instant.now(FIXED_CLOCK).plusSeconds(30));
        adapter.putAccounts("key-1", accounts, Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations, times(2)).set(eq(ACCOUNTS_KEY), anyString(), eq(Duration.ofSeconds(30)));
    }

    @Test
    void shouldNotCarryAFailedReadIntoTheNextRead() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY))
                .thenThrow(new RedisConnectionFailureException("simulated outage"))
                .thenReturn(null);
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);

        adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK));
        assertThat(adapter.getAccounts("key-1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putAccounts("key-1", new CorporateAccountListResult(List.of(), false), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations).set(eq(ACCOUNTS_KEY), anyString(), eq(Duration.ofSeconds(30)));
    }

    @Test
    void shouldSkipCacheWriteWhenRedisWriteFails() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("simulated outage"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        RedisCorporateCacheAdapter adapter = adapter(redisTemplate, FIXED_CLOCK);
        CorporateAccountListResult payload = new CorporateAccountListResult(List.of(), false);

        assertThatCode(() -> adapter.putAccounts("key-1", payload, Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        assertThat(fallbackCount("accounts", "write", "redis_error")).isEqualTo(1.0);
    }

    /**
     * The stubbed mapper is a fault-injection seam: the default Jackson 3 mapper serializes these records without
     * failing, so a serialization failure cannot be produced with real values.
     */
    @Test
    void shouldSkipCacheWriteWhenPayloadCannotBeSerialized() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any())).thenThrow(new SimulatedJacksonException());
        RedisCorporateCacheAdapter adapter =
                new RedisCorporateCacheAdapter(redisTemplate, failingMapper, properties(), FIXED_CLOCK, registry,
                        new UnservedReadMarker());
        CorporateAccountListResult payload = new CorporateAccountListResult(List.of(), false);

        assertThatCode(() -> adapter.putAccounts("key-1", payload, Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("accounts", "write", "serialization")).isEqualTo(1.0);
    }

    private RedisCorporateCacheAdapter adapter(StringRedisTemplate redisTemplate, Clock clock) {
        return new RedisCorporateCacheAdapter(redisTemplate, objectMapper(), properties(), clock, registry,
                new UnservedReadMarker());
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

    private static CorporateCacheProperties properties() {
        CorporateCacheProperties properties = new CorporateCacheProperties();
        properties.setKeyPrefix("openfinance:businessfinancialdata");
        properties.setTtl(Duration.ofSeconds(30));
        properties.setEtagTtl(Duration.ofSeconds(30));
        return properties;
    }

    private static ObjectMapper objectMapper() {
        return JsonMapper.builder()
                .findAndAddModules()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .build();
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
