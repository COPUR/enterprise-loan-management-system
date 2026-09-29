package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateBalanceListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporatePagedResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateTransactionSnapshot;
import com.enterprise.openfinance.businessfinancialdata.domain.port.out.CorporateCachePort;
import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(prefix = "openfinance.businessfinancialdata.cache", name = "mode", havingValue = "redis", matchIfMissing = true)
public class RedisCorporateCacheAdapter implements CorporateCachePort {

    static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisCorporateCacheAdapter.class);
    private static final String ACCOUNTS_NAMESPACE = "accounts";
    private static final String BALANCES_NAMESPACE = "balances";
    private static final String TRANSACTIONS_NAMESPACE = "transactions";
    private static final String OPERATION_READ = "read";
    private static final String OPERATION_WRITE = "write";
    private static final String OPERATION_EVICT = "evict";
    private static final String REASON_DESERIALIZATION = "deserialization";
    private static final String REASON_SERIALIZATION = "serialization";
    private static final String REASON_REDIS_ERROR = "redis_error";
    private static final String REASON_TIMEOUT = "timeout";
    private static final String NULL_PAYLOAD_ERROR_TYPE = "NullPayload";
    private static final long WARNING_INTERVAL_MILLIS = Duration.ofSeconds(60).toMillis();
    private static final long NEVER_WARNED = Long.MIN_VALUE;

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CorporateCacheProperties properties;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final ConcurrentMap<String, AtomicLong> lastWarningMillis = new ConcurrentHashMap<>();
    /**
     * The key whose read on this thread Redis could not serve (timeout or error). The write that follows that read in
     * the same request is skipped, so a miss during a Redis outage costs one bounded timeout, not two (HLD 15.3).
     */
    private final ThreadLocal<String> unservedReadKey = new ThreadLocal<>();

    public RedisCorporateCacheAdapter(StringRedisTemplate redisTemplate,
                                      ObjectMapper objectMapper,
                                      CorporateCacheProperties properties,
                                      Clock corporateTreasuryClock,
                                      MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.clock = corporateTreasuryClock;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public Optional<CorporateAccountListResult> getAccounts(String key, Instant now) {
        return get(ACCOUNTS_NAMESPACE, key, CorporateAccountListResult.class);
    }

    @Override
    public void putAccounts(String key, CorporateAccountListResult value, Instant expiresAt) {
        put(ACCOUNTS_NAMESPACE, key, value, expiresAt);
    }

    @Override
    public Optional<CorporateBalanceListResult> getBalances(String key, Instant now) {
        return get(BALANCES_NAMESPACE, key, CorporateBalanceListResult.class);
    }

    @Override
    public void putBalances(String key, CorporateBalanceListResult value, Instant expiresAt) {
        put(BALANCES_NAMESPACE, key, value, expiresAt);
    }

    @Override
    public Optional<CorporatePagedResult<CorporateTransactionSnapshot>> getTransactions(String key, Instant now) {
        JavaType targetType = objectMapper.getTypeFactory().constructParametricType(
                CorporatePagedResult.class,
                CorporateTransactionSnapshot.class
        );
        return get(TRANSACTIONS_NAMESPACE, key, targetType);
    }

    @Override
    public void putTransactions(String key,
                                CorporatePagedResult<CorporateTransactionSnapshot> value,
                                Instant expiresAt) {
        put(TRANSACTIONS_NAMESPACE, key, value, expiresAt);
    }

    private <T> Optional<T> get(String namespace, String key, Class<T> targetType) {
        return get(namespace, key, objectMapper.getTypeFactory().constructType(targetType));
    }

    private <T> Optional<T> get(String namespace, String key, JavaType targetType) {
        String cacheKey = composeKey(namespace, key);
        unservedReadKey.remove();
        String payload;
        try {
            payload = redisTemplate.opsForValue().get(cacheKey);
        } catch (DataAccessException exception) {
            // Redis unavailable or slow: a miss without eviction, answered by the read model (HLD 15.3, 19.2).
            recordFallback(namespace, OPERATION_READ, reasonFor(exception), exception.getClass().getSimpleName());
            unservedReadKey.set(cacheKey);
            return Optional.empty();
        }
        if (payload == null || payload.isBlank()) {
            return Optional.empty();
        }
        T value;
        try {
            value = objectMapper.readValue(payload, targetType);
        } catch (JacksonException exception) {
            // Only the class name is recorded: Jackson messages embed cached payload values (HLD 18.3).
            return discardUnreadable(namespace, cacheKey, exception.getClass().getSimpleName());
        }
        if (value == null) {
            return discardUnreadable(namespace, cacheKey, NULL_PAYLOAD_ERROR_TYPE);
        }
        return Optional.of(value);
    }

    private <T> Optional<T> discardUnreadable(String namespace, String cacheKey, String errorType) {
        recordFallback(namespace, OPERATION_READ, REASON_DESERIALIZATION, errorType);
        evict(namespace, cacheKey);
        return Optional.empty();
    }

    private void evict(String namespace, String cacheKey) {
        try {
            redisTemplate.delete(cacheKey);
        } catch (DataAccessException exception) {
            recordFallback(namespace, OPERATION_EVICT, reasonFor(exception), exception.getClass().getSimpleName());
        }
    }

    private static String reasonFor(DataAccessException exception) {
        return exception instanceof QueryTimeoutException ? REASON_TIMEOUT : REASON_REDIS_ERROR;
    }

    private void recordFallback(String namespace, String operation, String reason, String errorType) {
        meterRegistry.counter(FALLBACK_METRIC, "cache", namespace, "operation", operation, "reason", reason).increment();
        if (REASON_REDIS_ERROR.equals(reason) || REASON_TIMEOUT.equals(reason)) {
            LOGGER.debug("Redis cache {} failed; continuing without cache [cache={}, errorType={}]",
                    operation, namespace, errorType);
        } else if (isWarningDue(namespace)) {
            LOGGER.warn("Redis cache {} skipped; entry not usable [cache={}, reason={}, errorType={}]",
                    operation, namespace, reason, errorType);
        }
    }

    private boolean isWarningDue(String namespace) {
        long nowMillis = clock.millis();
        AtomicLong lastWarning = lastWarningMillis.computeIfAbsent(namespace, ignored -> new AtomicLong(NEVER_WARNED));
        long previous = lastWarning.get();
        boolean due = previous == NEVER_WARNED || nowMillis - previous >= WARNING_INTERVAL_MILLIS;
        return due && lastWarning.compareAndSet(previous, nowMillis);
    }

    private <T> void put(String namespace, String key, T value, Instant expiresAt) {
        String cacheKey = composeKey(namespace, key);
        if (followsUnservedRead(cacheKey)) {
            return;
        }
        Duration ttl = Duration.between(Instant.now(clock), expiresAt);
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }
        String payload;
        try {
            payload = objectMapper.writeValueAsString(value);
        } catch (JacksonException exception) {
            recordFallback(namespace, OPERATION_WRITE, REASON_SERIALIZATION, exception.getClass().getSimpleName());
            return;
        }
        try {
            redisTemplate.opsForValue().set(cacheKey, payload, ttl);
        } catch (DataAccessException exception) {
            // Cache writes are best-effort: count the failure and continue (HLD 15.3).
            recordFallback(namespace, OPERATION_WRITE, reasonFor(exception), exception.getClass().getSimpleName());
        }
    }

    private boolean followsUnservedRead(String cacheKey) {
        String unserved = unservedReadKey.get();
        if (unserved == null) {
            return false;
        }
        unservedReadKey.remove();
        return unserved.equals(cacheKey);
    }

    private String composeKey(String namespace, String key) {
        return properties.getKeyPrefix() + ':' + namespace + ':' + key;
    }
}
