package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Remembers, per thread, the latest Redis cache read that Redis could not serve (timeout or Redis error), so the Redis
 * writes that follow it in the same request are skipped and a miss during a Redis stall costs one bounded command
 * timeout, not one per command (HLD 15.3 "bounded timeout and fall back", HLD ADR-007 "bounded timeouts").
 * <p>
 * One instance is shared by {@link RedisCorporateCacheAdapter} and {@link RedisCorporateTransactionEtagCache}:
 * <ul>
 *     <li>every Redis cache read calls {@link #readStarted()} first and {@link #readUnserved(String)} when Redis fails,
 *     so the marker always describes the thread's most recent read;</li>
 *     <li>the page write skips when its own key's read was unserved ({@link #isUnserved(String)});</li>
 *     <li>the transactions ETag write, which has no read of its own in the request, skips when the request's most
 *     recent read was unserved ({@link #latestReadUnserved()}).</li>
 * </ul>
 * The marker is cleared only when the next read starts. That is safe because every request path that writes to these
 * caches reads first, on the same thread; a new write path must keep that order.
 */
@Component
@ConditionalOnProperty(prefix = "openfinance.businessfinancialdata.cache", name = "mode", havingValue = "redis", matchIfMissing = true)
final class UnservedReadMarker {

    private final ThreadLocal<String> unservedKey = new ThreadLocal<>();

    /** A Redis cache read starts on this thread: forget any earlier unserved read. */
    void readStarted() {
        unservedKey.remove();
    }

    /** Redis could not serve the read of {@code cacheKey} on this thread. */
    void readUnserved(String cacheKey) {
        unservedKey.set(cacheKey);
    }

    /** True when this thread's most recent read was of {@code cacheKey} and Redis could not serve it. */
    boolean isUnserved(String cacheKey) {
        return cacheKey.equals(unservedKey.get());
    }

    /** True when Redis could not serve this thread's most recent read, whatever its key. */
    boolean latestReadUnserved() {
        return unservedKey.get() != null;
    }
}
