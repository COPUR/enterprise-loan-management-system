package com.enterprise.openfinance.paymentinitiation.infrastructure.cache;

import com.enterprise.openfinance.paymentinitiation.domain.model.IdempotencyRecord;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentIdempotencyPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.JdbcPaymentIdempotencyAdapter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;

@Primary
@Component
@ConditionalOnExpression("('${open-finance.persistence.mode:memory}' == 'jdbc' || "
        + "'${open-finance.persistence.mode:memory}' == 'jpa') && "
        + "'${open-finance.cache.idempotency-enabled:false}' == 'true'")
public class RedisBackedPaymentIdempotencyAdapter implements PaymentIdempotencyPort {

    private static final Logger LOG = LoggerFactory.getLogger(RedisBackedPaymentIdempotencyAdapter.class);
    private static final String KEY_PREFIX = "opf:idempotency:v1:";

    private final JdbcPaymentIdempotencyAdapter durableStore;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisBackedPaymentIdempotencyAdapter(
            JdbcPaymentIdempotencyAdapter durableStore,
            StringRedisTemplate redis,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.durableStore = durableStore;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public void acquireProcessingLock(String idempotencyKey, String tppId) {
        durableStore.acquireProcessingLock(idempotencyKey, tppId);
    }

    @Override
    public Optional<IdempotencyRecord> find(String idempotencyKey, String tppId, Instant now) {
        String cacheKey = cacheKey(idempotencyKey, tppId);
        Optional<IdempotencyRecord> cached = readCache(cacheKey, now);
        if (cached.isPresent()) {
            return cached;
        }

        Optional<IdempotencyRecord> durable = durableStore.find(idempotencyKey, tppId, now);
        durable.ifPresent(record -> writeCache(cacheKey, record));
        return durable;
    }

    @Override
    public void save(IdempotencyRecord record) {
        durableStore.save(record);
        writeCache(cacheKey(record.idempotencyKey(), record.tppId()), record);
    }

    private Optional<IdempotencyRecord> readCache(String cacheKey, Instant now) {
        try {
            String json = redis.opsForValue().get(cacheKey);
            if (json == null) {
                return Optional.empty();
            }
            IdempotencyRecord record = objectMapper.readValue(json, IdempotencyRecord.class);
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

    private void writeCache(String cacheKey, IdempotencyRecord record) {
        Duration ttl = Duration.between(Instant.now(clock), record.expiresAt());
        if (ttl.isNegative() || ttl.isZero()) {
            return;
        }
        try {
            redis.opsForValue().set(cacheKey, objectMapper.writeValueAsString(record), ttl);
        } catch (RuntimeException | JsonProcessingException exception) {
            LOG.warn("Redis idempotency write skipped: {}", exception.getClass().getSimpleName());
        }
    }

    private static String cacheKey(String idempotencyKey, String tppId) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((tppId + ':' + idempotencyKey).getBytes(StandardCharsets.UTF_8));
            return KEY_PREFIX + HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
