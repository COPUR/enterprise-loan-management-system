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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Cache-aside in front of the durable idempotency store. PostgreSQL stays the authority: Redis
 * is written only after the durable commit, a cached value is replayed only for the scope that
 * requested it, and any unreadable, foreign or unknown-version entry is a miss.
 */
@Primary
@Component
@ConditionalOnExpression("('${open-finance.persistence.mode:memory}' == 'jdbc' || "
        + "'${open-finance.persistence.mode:memory}' == 'jpa') && "
        + "'${open-finance.cache.idempotency-enabled:false}' == 'true'")
public class RedisBackedPaymentIdempotencyAdapter implements PaymentIdempotencyPort {

    private static final Logger LOG = LoggerFactory.getLogger(RedisBackedPaymentIdempotencyAdapter.class);
    private static final String KEY_PREFIX = "opf:idempotency:v2:";
    private static final int CACHE_FORMAT_VERSION = 2;
    private static final ObjectMapper CACHE_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final JdbcPaymentIdempotencyAdapter durableStore;
    private final StringRedisTemplate redis;
    private final Clock clock;

    public RedisBackedPaymentIdempotencyAdapter(
            JdbcPaymentIdempotencyAdapter durableStore,
            StringRedisTemplate redis,
            Clock clock
    ) {
        this.durableStore = durableStore;
        this.redis = redis;
        this.clock = clock;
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
            return cached;
        }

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
        try {
            String json = redis.opsForValue().get(cacheKey);
            if (json == null) {
                return Optional.empty();
            }
            CachedIdempotencyRecord cached = CACHE_MAPPER.readValue(json, CachedIdempotencyRecord.class);
            if (cached.v() != CACHE_FORMAT_VERSION) {
                return Optional.empty();
            }
            IdempotencyRecord record = cached.toDomain();
            if (!scope.equals(new IdempotencyScope(record.tppId(), record.idempotencyKey()))) {
                LOG.warn("Redis idempotency entry belongs to another scope; evicted and read from PostgreSQL");
                evict(cacheKey);
                return Optional.empty();
            }
            if (record.isExpired(now)) {
                redis.delete(cacheKey);
                return Optional.empty();
            }
            return Optional.of(record);
        } catch (RuntimeException | JsonProcessingException exception) {
            LOG.warn("Redis idempotency read degraded to PostgreSQL: {}", exception.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private void evict(String cacheKey) {
        try {
            redis.delete(cacheKey);
        } catch (RuntimeException exception) {
            LOG.warn("Redis idempotency eviction skipped: {}", exception.getClass().getSimpleName());
        }
    }

    /** Best effort: a failure is logged and never fails a committed payment. */
    private void writeCache(String cacheKey, IdempotencyRecord record) {
        Duration ttl = Duration.between(Instant.now(clock), record.expiresAt());
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }
        try {
            redis.opsForValue().set(cacheKey, CACHE_MAPPER.writeValueAsString(CachedIdempotencyRecord.from(record)), ttl);
        } catch (RuntimeException | JsonProcessingException exception) {
            LOG.warn("Redis idempotency write skipped: {}", exception.getClass().getSimpleName());
        }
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
