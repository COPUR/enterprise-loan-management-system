package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Records a read-cache fallback for this service's Redis caches (XD-18, HLD 15.3, 21.1): it increments
 * {@code openfinance_cache_fallback_total{cache, operation, reason}} and writes one log line that carries the cache name,
 * the operation and the exception class only, never a key, payload or exception message (HLD 11.5, 18.3). Redis errors
 * and timeouts log at DEBUG, because the counter and its alert carry them; unusable entries log a WARN at most once a
 * minute per cache. Shared by {@link RedisCorporateCacheAdapter} and {@link RedisCorporateTransactionEtagCache}, which
 * each pass their own logger so the log category stays the class that failed over.
 */
final class CacheFallbackRecorder {

    static final String METRIC = "openfinance_cache_fallback_total";
    static final String OPERATION_READ = "read";
    static final String OPERATION_WRITE = "write";
    static final String OPERATION_EVICT = "evict";
    static final String REASON_DESERIALIZATION = "deserialization";
    static final String REASON_SERIALIZATION = "serialization";

    private static final String REASON_REDIS_ERROR = "redis_error";
    private static final String REASON_TIMEOUT = "timeout";
    private static final long WARNING_INTERVAL_MILLIS = Duration.ofSeconds(60).toMillis();
    private static final long NEVER_WARNED = Long.MIN_VALUE;

    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final Logger logger;
    private final ConcurrentMap<String, AtomicLong> lastWarningMillis = new ConcurrentHashMap<>();

    CacheFallbackRecorder(MeterRegistry meterRegistry, Clock clock, Logger logger) {
        this.meterRegistry = meterRegistry;
        this.clock = clock;
        this.logger = logger;
    }

    /** Redis could not serve the operation: {@code reason} is {@code timeout} for a command timeout, else {@code redis_error}. */
    void redisFailure(String cache, String operation, DataAccessException exception) {
        String reason = exception instanceof QueryTimeoutException ? REASON_TIMEOUT : REASON_REDIS_ERROR;
        count(cache, operation, reason);
        logger.debug("Redis cache {} failed; continuing without cache [cache={}, errorType={}]",
                operation, cache, exception.getClass().getSimpleName());
    }

    /** The entry could not be read or written as JSON ({@code deserialization} or {@code serialization}). */
    void unusableEntry(String cache, String operation, String reason, String errorType) {
        count(cache, operation, reason);
        if (isWarningDue(cache)) {
            logger.warn("Redis cache {} skipped; entry not usable [cache={}, reason={}, errorType={}]",
                    operation, cache, reason, errorType);
        }
    }

    private void count(String cache, String operation, String reason) {
        meterRegistry.counter(METRIC, "cache", cache, "operation", operation, "reason", reason).increment();
    }

    private boolean isWarningDue(String cache) {
        long nowMillis = clock.millis();
        AtomicLong lastWarning = lastWarningMillis.computeIfAbsent(cache, ignored -> new AtomicLong(NEVER_WARNED));
        long previous = lastWarning.get();
        boolean due = previous == NEVER_WARNED || nowMillis - previous >= WARNING_INTERVAL_MILLIS;
        return due && lastWarning.compareAndSet(previous, nowMillis);
    }
}
