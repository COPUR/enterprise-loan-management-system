package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyScope;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentResult;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnDurablePersistence;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Cache-aside in front of the durable idempotency store. PostgreSQL stays the authority: Redis
 * is written only after the durable commit, a cached value is replayed only for the scope that
 * requested it, and any unreadable, foreign or unknown-version entry is a miss.
 *
 * <p>Every lookup is counted as a hit or a miss, and every Redis fallback increments the shared
 * {@code openfinance_cache_fallback_total} counter with bounded labels only (cache, operation,
 * reason), so the Redis fallback-surge alert sees provider outages (HLD 15.3, 21.1, 21.3). Redis
 * outages log at DEBUG because the counter drives the alert; unusable entries log a WARN at most
 * once a minute per kind, with the exception class only, never a key or payload value.
 */
@Primary
@Component
@ConditionalOnDurablePersistence
@ConditionalOnProperty(prefix = "open-finance.cache", name = "idempotency-enabled", havingValue = "true")
public class RedisBackedPaymentIdempotencyAdapter implements PaymentIdempotencyPort {

    static final String FALLBACK_METRIC = "openfinance_cache_fallback_total";
    static final String REQUEST_METRIC = "openfinance_cache_requests_total";

    private static final Logger LOG = LoggerFactory.getLogger(RedisBackedPaymentIdempotencyAdapter.class);
    private static final String CACHE = "idempotency";
    private static final String READ = "read";
    private static final String WRITE = "write";
    private static final String EVICT = "evict";
    private static final String TIMEOUT = "timeout";
    private static final String REDIS_ERROR = "redis_error";
    private static final String DESERIALIZATION = "deserialization";
    private static final String SERIALIZATION = "serialization";
    private static final long WARNING_INTERVAL_MILLIS = Duration.ofSeconds(60).toMillis();
    private static final long NEVER_WARNED = Long.MIN_VALUE;
    private static final String KEY_PREFIX = "opf:idempotency:v2:";
    private static final int CACHE_FORMAT_VERSION = 2;
    private static final ObjectMapper CACHE_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final JdbcPaymentIdempotencyAdapter durableStore;
    private final StringRedisTemplate redis;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Counter hits;
    private final Counter misses;
    private final ConcurrentMap<String, AtomicLong> lastWarningMillis = new ConcurrentHashMap<>();

    public RedisBackedPaymentIdempotencyAdapter(
            JdbcPaymentIdempotencyAdapter durableStore,
            StringRedisTemplate redis,
            Clock clock,
            MeterRegistry meterRegistry
    ) {
        this.durableStore = durableStore;
        this.redis = redis;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.hits = meterRegistry.counter(REQUEST_METRIC, "cache", CACHE, "result", "hit");
        this.misses = meterRegistry.counter(REQUEST_METRIC, "cache", CACHE, "result", "miss");
        // Registered at 0, so the first fallback of a pod is visible to rate() and increase().
        for (String reason : List.of(TIMEOUT, REDIS_ERROR)) {
            fallbackCounter(READ, reason);
            fallbackCounter(WRITE, reason);
            fallbackCounter(EVICT, reason);
        }
        fallbackCounter(READ, DESERIALIZATION);
        fallbackCounter(WRITE, SERIALIZATION);
    }

    @Override
    public void acquireProcessingLock(String idempotencyKey, String tppId) {
        durableStore.acquireProcessingLock(idempotencyKey, tppId);
    }

    @Override
    public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
        IdempotencyScope scope = new IdempotencyScope(tppId, idempotencyKey);
        String cacheKey = cacheKey(scope);
        Optional<IdempotencyRecord> cached = readCache(cacheKey, scope, now);
        if (cached.isPresent()) {
            hits.increment();
            return cached;
        }
        misses.increment();

        Optional<IdempotencyRecord> durable = durableStore.find(idempotencyKey, tppId, now);
        durable.ifPresent(record -> writeCache(cacheKey, record));
        return durable;
    }

    /**
     * Persists the binding durably, then caches it only once the surrounding transaction has
     * committed, so a rolled-back request never leaves a replayable result in Redis.
     */
    @Override
    public void save(IdempotencyRecord record) {
        durableStore.save(record);
        String cacheKey = cacheKey(new IdempotencyScope(record.tppId(), record.idempotencyKey()));
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            writeCache(cacheKey, record);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                writeCache(cacheKey, record);
            }
        });
    }

    private Optional<IdempotencyRecord> readCache(String cacheKey, IdempotencyScope scope, Instant now) {
        String json;
        try {
            json = redis.opsForValue().get(cacheKey);
        } catch (RuntimeException exception) {
            // Redis unavailable or slow: a miss answered by PostgreSQL (HLD 15.3), no eviction.
            recordFallback(READ, redisFailureReason(exception), exception);
            return Optional.empty();
        }
        if (json == null) {
            return Optional.empty();
        }
        IdempotencyRecord record;
        try {
            CachedIdempotencyRecord cached = CACHE_MAPPER.readValue(json, CachedIdempotencyRecord.class);
            if (cached.v() != CACHE_FORMAT_VERSION) {
                return Optional.empty();
            }
            record = cached.toDomain();
        } catch (JsonProcessingException | RuntimeException unreadable) {
            recordFallback(READ, DESERIALIZATION, unreadable);
            evict(cacheKey);
            return Optional.empty();
        }
        if (!scope.equals(new IdempotencyScope(record.tppId(), record.idempotencyKey()))) {
            if (isWarningDue("foreign-scope")) {
                LOG.warn("Redis idempotency entry belongs to another scope; evicted and read from PostgreSQL");
            }
            evict(cacheKey);
            return Optional.empty();
        }
        if (record.isExpired(now)) {
            evict(cacheKey);
            return Optional.empty();
        }
        return Optional.of(record);
    }

    private void evict(String cacheKey) {
        try {
            redis.delete(cacheKey);
        } catch (RuntimeException exception) {
            recordFallback(EVICT, redisFailureReason(exception), exception);
        }
    }

    /** Best effort: a failure is counted and never fails a committed payment. */
    private void writeCache(String cacheKey, IdempotencyRecord record) {
        Duration ttl = Duration.between(Instant.now(clock), record.expiresAt());
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }
        String json;
        try {
            json = CACHE_MAPPER.writeValueAsString(CachedIdempotencyRecord.from(record));
        } catch (JsonProcessingException | RuntimeException unwritable) {
            recordFallback(WRITE, SERIALIZATION, unwritable);
            return;
        }
        try {
            redis.opsForValue().set(cacheKey, json, ttl);
        } catch (RuntimeException exception) {
            recordFallback(WRITE, redisFailureReason(exception), exception);
        }
    }

    /** Lettuce command timeouts surface as Spring's QueryTimeoutException; anything else is an error. */
    private static String redisFailureReason(RuntimeException exception) {
        return exception instanceof QueryTimeoutException ? TIMEOUT : REDIS_ERROR;
    }

    private void recordFallback(String operation, String reason, Exception exception) {
        fallbackCounter(operation, reason).increment();
        if (TIMEOUT.equals(reason) || REDIS_ERROR.equals(reason)) {
            LOG.debug("Redis idempotency {} fell back to PostgreSQL [reason={}, errorType={}]",
                    operation, reason, exception.getClass().getSimpleName());
        } else if (isWarningDue(operation + ":" + reason)) {
            LOG.warn("Redis idempotency {} skipped; entry not usable [reason={}, errorType={}]",
                    operation, reason, exception.getClass().getSimpleName());
        }
    }

    private Counter fallbackCounter(String operation, String reason) {
        return meterRegistry.counter(FALLBACK_METRIC, "cache", CACHE, "operation", operation, "reason", reason);
    }

    private boolean isWarningDue(String kind) {
        long nowMillis = clock.millis();
        AtomicLong lastWarning = lastWarningMillis.computeIfAbsent(kind, ignored -> new AtomicLong(NEVER_WARNED));
        long previous = lastWarning.get();
        boolean due = previous == NEVER_WARNED || nowMillis - previous >= WARNING_INTERVAL_MILLIS;
        return due && lastWarning.compareAndSet(previous, nowMillis);
    }

    private static String cacheKey(IdempotencyScope scope) {
        return KEY_PREFIX + scope.sha256Hex();
    }

    /** Cache wire format, versioned independently of the domain record. */
    record CachedIdempotencyRecord(
            int v,
            String tppId,
            String idempotencyKey,
            String requestHash,
            String paymentId,
            String consentId,
            String status,
            String interactionId,
            Instant paymentCreatedAt,
            Instant createdAt,
            Instant expiresAt
    ) {
        static CachedIdempotencyRecord from(IdempotencyRecord record) {
            PaymentResult result = record.result();
            return new CachedIdempotencyRecord(
                    CACHE_FORMAT_VERSION,
                    record.tppId(),
                    record.idempotencyKey(),
                    record.requestHash(),
                    result.paymentId(),
                    result.consentId(),
                    result.status().name(),
                    result.interactionId(),
                    result.createdAt(),
                    record.createdAt(),
                    record.expiresAt()
            );
        }

        IdempotencyRecord toDomain() {
            return new IdempotencyRecord(
                    idempotencyKey,
                    tppId,
                    requestHash,
                    new PaymentResult(
                            paymentId,
                            consentId,
                            PaymentStatus.valueOf(status),
                            interactionId,
                            paymentCreatedAt,
                            false
                    ),
                    createdAt,
                    expiresAt
            );
        }
    }
}
