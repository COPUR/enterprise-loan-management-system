package com.amanahfi.gateway.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded-capacity, TTL-enforcing in-memory DPoP {@code jti} replay cache keyed by {@code (jkt, jti)}.
 */
@Component
public class InMemoryDPoPReplayCache implements DPoPReplayCache {

    private record ReplayKey(String jkt, String jti) {
    }

    private final ConcurrentHashMap<ReplayKey, Instant> entries = new ConcurrentHashMap<>();
    private final int maxEntries;

    @Autowired
    public InMemoryDPoPReplayCache(DPoPProperties properties) {
        this(properties.getMaxReplayCacheSize());
    }

    public InMemoryDPoPReplayCache(int maxEntries) {
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        this.maxEntries = maxEntries;
    }

    @Override
    public boolean markIfUnused(String jkt, String jti, Duration ttl, Instant now) {
        if (jkt == null || jkt.isBlank()
                || jti == null || jti.isBlank()
                || ttl == null || ttl.isZero() || ttl.isNegative()
                || now == null) {
            return false;
        }
        Instant expiresAt = now.plus(ttl);
        ReplayKey key = new ReplayKey(jkt, jti);

        Instant existing = entries.get(key);
        if (existing != null && existing.isAfter(now)) {
            return false;
        }

        if (entries.size() >= maxEntries) {
            evictExpiredOrOldest(now);
        }

        boolean[] inserted = {false};
        entries.compute(key, (ignored, existingExpiry) -> {
            if (existingExpiry != null && existingExpiry.isAfter(now)) {
                return existingExpiry;
            }
            inserted[0] = true;
            return expiresAt;
        });
        return inserted[0];
    }

    int size() {
        return entries.size();
    }

    private synchronized void evictExpiredOrOldest(Instant now) {
        entries.entrySet().removeIf(entry -> !entry.getValue().isAfter(now));
        while (entries.size() >= maxEntries) {
            ReplayKey earliestKey = null;
            Instant earliestExpiry = null;
            for (Map.Entry<ReplayKey, Instant> entry : entries.entrySet()) {
                if (earliestExpiry == null || entry.getValue().isBefore(earliestExpiry)) {
                    earliestExpiry = entry.getValue();
                    earliestKey = entry.getKey();
                }
            }
            if (earliestKey == null) {
                break;
            }
            entries.remove(earliestKey, earliestExpiry);
        }
    }
}
