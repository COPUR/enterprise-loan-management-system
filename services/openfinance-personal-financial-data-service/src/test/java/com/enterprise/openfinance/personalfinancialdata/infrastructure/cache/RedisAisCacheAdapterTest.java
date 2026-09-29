package com.enterprise.openfinance.personalfinancialdata.infrastructure.cache;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.model.BalanceSnapshot;
import com.enterprise.openfinance.personalfinancialdata.infrastructure.config.AisCacheProperties;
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
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class RedisAisCacheAdapterTest {

    /** The XD-18 metric contract read by the OpenFinanceReadCacheFallbackSurge alert; hard-coded so a rename fails here. */
    private static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final String ACCOUNTS_KEY = "test:personal:accounts:consent:1";
    private static final String BALANCES_KEY = "test:personal:balances:consent:1";
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-02-10T12:00:00Z"), ZoneOffset.UTC);

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private final MeterRegistry registry = new SimpleMeterRegistry();

    private final Logger adapterLogger = (Logger) LoggerFactory.getLogger(RedisAisCacheAdapter.class);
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
    void shouldPutAndGetAccountsFromRedis() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        ObjectMapper objectMapper = tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build();
        AisCacheProperties properties = new AisCacheProperties();
        properties.setKeyPrefix("test:personal");

        RedisAisCacheAdapter adapter = new RedisAisCacheAdapter(redisTemplate, objectMapper, properties, FIXED_CLOCK, registry);

        List<AccountSnapshot> accounts = List.of(new AccountSnapshot(
                "ACC-1",
                "PSU-1",
                "AE210001",
                "AED",
                "Current",
                "Enabled",
                "IBAN",
                "Primary"
        ));

        adapter.putAccounts("consent:1", accounts, Instant.parse("2026-02-10T12:00:30Z"));

        verify(valueOperations).set(
                eq(ACCOUNTS_KEY),
                startsWith("["),
                eq(Duration.ofSeconds(30))
        );

        when(valueOperations.get(ACCOUNTS_KEY))
                .thenReturn(objectMapper.writeValueAsString(accounts));

        assertThat(adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK))).hasValue(accounts);
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldSkipPutWhenExpiryIsInPast() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        AisCacheProperties properties = new AisCacheProperties();
        RedisAisCacheAdapter adapter = new RedisAisCacheAdapter(
                redisTemplate,
                tools.jackson.databind.json.JsonMapper.builder().findAndAddModules().build(),
                properties,
                FIXED_CLOCK,
                registry
        );

        List<BalanceSnapshot> balances = List.of(new BalanceSnapshot(
                "ACC-1",
                "InterimBooked",
                new BigDecimal("25.00"),
                "AED",
                Instant.parse("2026-02-10T11:55:00Z")
        ));

        adapter.putBalances("consent:1", balances, Instant.parse("2026-02-10T11:59:59Z"));

        verify(valueOperations, never()).set(any(String.class), any(String.class), any(Duration.class));
    }

    @Test
    void shouldReturnEmptyWithoutEvictionWhenPayloadAbsent() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn(null);

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate, never()).delete(anyString());
        assertThat(registry.find(FALLBACK_METRIC).counters()).isEmpty();
    }

    @Test
    void shouldTreatMalformedAccountsPayloadAsCacheMissAndEvictIt() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNTS_KEY);
        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(1.0);
    }

    @Test
    void shouldTreatLiteralNullPayloadAsCacheMissAndEvictIt() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("null");

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNTS_KEY);
        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(1.0);
        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .asString()
                .contains("cache=accounts", "errorType=NullPayload");
    }

    @Test
    void shouldTreatLegacyShapedAccountsPayloadAsCacheMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("[{\"accountId\":\"ACC-1\"}]");

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(ACCOUNTS_KEY);
    }

    @Test
    void shouldTreatWrongJsonShapeBalancesPayloadAsCacheMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(BALANCES_KEY)).thenReturn("{\"accountId\":\"ACC-1\"}");

        assertThat(adapter(FIXED_CLOCK).getBalances("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        verify(redisTemplate).delete(BALANCES_KEY);
    }

    @Test
    void shouldReportCacheMissEvenWhenEvictionFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("simulated outage"));

        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);
        AtomicReference<Optional<List<AccountSnapshot>>> result = new AtomicReference<>();

        assertThatCode(() -> result.set(adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK))))
                .doesNotThrowAnyException();
        assertThat(result.get()).isEmpty();
        assertThat(fallbackCount("accounts", "evict", "redis_error")).isEqualTo(1.0);
    }

    @Test
    void shouldNotWritePayloadValuesOrKeysToLogsWhenEntryIsUnreadable() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(BALANCES_KEY)).thenReturn("[{\"accountId\":\"ACC-1\",\"balanceType\":\"InterimBooked\","
                + "\"amount\":\"12x-SECRET\",\"currency\":\"AED\",\"asOf\":\"2026-02-10T11:55:00Z\"}]");

        assertThat(adapter(FIXED_CLOCK).getBalances("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(warnings()).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).contains("cache=balances");
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoEventLeaks("12x-SECRET", "consent:1", BALANCES_KEY);
    }

    @Test
    void shouldNotLeakKeyOrExceptionMessageOnDebugPath() {
        adapterLogger.setLevel(Level.DEBUG);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        when(redisTemplate.delete(anyString())).thenThrow(new RedisConnectionFailureException("host:6379 simulated"));

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();

        assertThat(logEvents.list)
                .filteredOn(event -> event.getLevel() == Level.DEBUG)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.getFormattedMessage()).contains("cache=accounts", "errorType=RedisConnectionFailureException");
                    assertThat(event.getThrowableProxy()).isNull();
                });
        assertNoEventLeaks("host:6379", "simulated", "consent:1", ACCOUNTS_KEY);
    }

    @Test
    void shouldRateLimitUnreadableEntryWarnings() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);

        adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK));
        adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK));

        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(2.0);
        assertThat(warnings()).hasSize(1);
    }

    @Test
    void shouldLogUnreadableEntryWarningAgainOnceRateLimitWindowHasPassed() {
        MutableClock clock = new MutableClock(Instant.parse("2026-02-10T12:00:00Z"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenReturn("{not-json");
        RedisAisCacheAdapter adapter = adapter(clock);

        adapter.getAccounts("consent:1", clock.instant());
        clock.advance(Duration.ofSeconds(59));
        adapter.getAccounts("consent:1", clock.instant());
        clock.advance(Duration.ofSeconds(1));
        adapter.getAccounts("consent:1", clock.instant());

        assertThat(fallbackCount("accounts", "read", "deserialization")).isEqualTo(3.0);
        assertThat(warnings()).hasSize(2);
    }

    @Test
    void shouldTreatRedisReadFailureAsCacheMiss() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));

        assertThat(adapter(FIXED_CLOCK).getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("accounts", "read", "redis_error")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldTreatRedisTimeoutAsCacheMissWithTimeoutReason() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(BALANCES_KEY)).thenThrow(new QueryTimeoutException("simulated"));

        assertThat(adapter(FIXED_CLOCK).getBalances("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        assertThat(fallbackCount("balances", "read", "timeout")).isEqualTo(1.0);
        verify(redisTemplate, never()).delete(anyString());
    }

    @Test
    void shouldSkipTheWriteThatFollowsAReadRedisCouldNotServe() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new QueryTimeoutException("simulated"));
        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);

        assertThat(adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putAccounts("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("accounts", "read", "timeout")).isEqualTo(1.0);
        assertThat(registry.find(FALLBACK_METRIC).tag("operation", "write").counters()).isEmpty();
    }

    @Test
    void shouldSkipOnlyTheWriteForTheKeyWhoseReadFailed() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY)).thenThrow(new RedisConnectionFailureException("simulated outage"));
        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);

        adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK));
        adapter.putBalances("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30));
        adapter.putAccounts("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations).set(BALANCES_KEY, "[]", Duration.ofSeconds(30));
        verify(valueOperations).set(ACCOUNTS_KEY, "[]", Duration.ofSeconds(30));
    }

    @Test
    void shouldNotCarryAFailedReadIntoTheNextRead() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(ACCOUNTS_KEY))
                .thenThrow(new RedisConnectionFailureException("simulated outage"))
                .thenReturn(null);
        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);

        adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK));
        assertThat(adapter.getAccounts("consent:1", Instant.now(FIXED_CLOCK))).isEmpty();
        adapter.putAccounts("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30));

        verify(valueOperations).set(ACCOUNTS_KEY, "[]", Duration.ofSeconds(30));
    }

    @Test
    void shouldSkipCacheWriteWhenRedisWriteFails() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        doThrow(new RedisConnectionFailureException("simulated outage"))
                .when(valueOperations).set(anyString(), anyString(), any(Duration.class));
        RedisAisCacheAdapter adapter = adapter(FIXED_CLOCK);

        assertThatCode(() -> adapter.putAccounts("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        assertThat(fallbackCount("accounts", "write", "redis_error")).isEqualTo(1.0);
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
        AisCacheProperties properties = new AisCacheProperties();
        properties.setKeyPrefix("test:personal");
        RedisAisCacheAdapter adapter = new RedisAisCacheAdapter(redisTemplate, failingMapper, properties, FIXED_CLOCK, registry);

        assertThatCode(() -> adapter.putBalances("consent:1", List.of(), Instant.now(FIXED_CLOCK).plusSeconds(30)))
                .doesNotThrowAnyException();
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
        assertThat(fallbackCount("balances", "write", "serialization")).isEqualTo(1.0);
    }

    private RedisAisCacheAdapter adapter(Clock clock) {
        AisCacheProperties properties = new AisCacheProperties();
        properties.setKeyPrefix("test:personal");
        return new RedisAisCacheAdapter(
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
