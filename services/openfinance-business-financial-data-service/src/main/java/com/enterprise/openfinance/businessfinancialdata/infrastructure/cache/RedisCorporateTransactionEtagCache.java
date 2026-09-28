package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Redis-backed ETag cache. A cache failure means "no ETag": {@link #get} reports a miss and {@link #put} is skipped,
 * so the controller still answers from a freshly computed ETag and never serves a stale 304 (HLD 15.3, 19.2).
 */
@Component
@ConditionalOnProperty(prefix = "openfinance.businessfinancialdata.cache", name = "mode", havingValue = "redis", matchIfMissing = true)
public class RedisCorporateTransactionEtagCache implements CorporateTransactionEtagCache {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisCorporateTransactionEtagCache.class);
    private static final String ETAG_NAMESPACE = "etag";
    private static final String OPERATION_READ = "read";
    private static final String OPERATION_WRITE = "write";
    private static final String REASON_REDIS_ERROR = "redis_error";
    private static final String REASON_TIMEOUT = "timeout";

    private final StringRedisTemplate redisTemplate;
    private final CorporateCacheProperties cacheProperties;
    private final MeterRegistry meterRegistry;

    public RedisCorporateTransactionEtagCache(StringRedisTemplate redisTemplate,
                                              CorporateCacheProperties cacheProperties,
                                              MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.cacheProperties = cacheProperties;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public Optional<String> get(String requestSignature) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(composeKey(requestSignature)));
        } catch (DataAccessException exception) {
            recordFallback(OPERATION_READ, exception);
            return Optional.empty();
        }
    }

    @Override
    public void put(String requestSignature, String etag) {
        try {
            redisTemplate.opsForValue().set(composeKey(requestSignature), etag, cacheProperties.getEtagTtl());
        } catch (DataAccessException exception) {
            recordFallback(OPERATION_WRITE, exception);
        }
    }

    private void recordFallback(String operation, DataAccessException exception) {
        String reason = exception instanceof QueryTimeoutException ? REASON_TIMEOUT : REASON_REDIS_ERROR;
        meterRegistry.counter(RedisCorporateCacheAdapter.FALLBACK_METRIC,
                "cache", ETAG_NAMESPACE, "operation", operation, "reason", reason).increment();
        // Only the class name is logged: the request signature embeds consent and account identifiers (HLD 18.3).
        LOGGER.debug("Redis cache {} failed; continuing without cache [cache={}, errorType={}]",
                operation, ETAG_NAMESPACE, exception.getClass().getSimpleName());
    }

    private String composeKey(String requestSignature) {
        return cacheProperties.getKeyPrefix() + ':' + ETAG_NAMESPACE + ':' + requestSignature;
    }
}
