package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import com.enterprise.openfinance.businessfinancialdata.infrastructure.config.CorporateCacheProperties;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Optional;

/**
 * Redis-backed ETag cache. A cache failure means "no ETag": {@link #get} reports a miss and {@link #put} is skipped,
 * so the controller still answers from a freshly computed ETag and never serves a stale 304 (HLD 15.3, 19.2).
 * <p>
 * {@link #put} is also skipped when Redis could not serve the request's most recent cache read (the transactions page
 * read, through the {@link UnservedReadMarker} shared with {@link RedisCorporateCacheAdapter}), so a
 * {@code /transactions} miss during a Redis stall costs one bounded command timeout, not two (HLD 15.3, HLD ADR-007).
 */
@Component
@ConditionalOnProperty(prefix = "openfinance.businessfinancialdata.cache", name = "mode", havingValue = "redis", matchIfMissing = true)
public class RedisCorporateTransactionEtagCache implements CorporateTransactionEtagCache {

    private static final Logger LOGGER = LoggerFactory.getLogger(RedisCorporateTransactionEtagCache.class);
    private static final String ETAG_NAMESPACE = "etag";

    private final StringRedisTemplate redisTemplate;
    private final CorporateCacheProperties cacheProperties;
    private final CacheFallbackRecorder fallbacks;
    private final UnservedReadMarker unservedReads;

    public RedisCorporateTransactionEtagCache(StringRedisTemplate redisTemplate,
                                              CorporateCacheProperties cacheProperties,
                                              MeterRegistry meterRegistry,
                                              UnservedReadMarker unservedReads) {
        this.redisTemplate = redisTemplate;
        this.cacheProperties = cacheProperties;
        // The ETag cache records only Redis failures, which are never rate-limited, so the system clock suffices.
        this.fallbacks = new CacheFallbackRecorder(meterRegistry, Clock.systemUTC(), LOGGER);
        this.unservedReads = unservedReads;
    }

    @Override
    public Optional<String> get(String requestSignature) {
        String cacheKey = composeKey(requestSignature);
        unservedReads.readStarted();
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(cacheKey));
        } catch (DataAccessException exception) {
            fallbacks.redisFailure(ETAG_NAMESPACE, CacheFallbackRecorder.OPERATION_READ, exception);
            unservedReads.readUnserved(cacheKey);
            return Optional.empty();
        }
    }

    @Override
    public void put(String requestSignature, String etag) {
        if (unservedReads.latestReadUnserved()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(composeKey(requestSignature), etag, cacheProperties.getEtagTtl());
        } catch (DataAccessException exception) {
            fallbacks.redisFailure(ETAG_NAMESPACE, CacheFallbackRecorder.OPERATION_WRITE, exception);
        }
    }

    private String composeKey(String requestSignature) {
        return cacheProperties.getKeyPrefix() + ':' + ETAG_NAMESPACE + ':' + requestSignature;
    }
}
