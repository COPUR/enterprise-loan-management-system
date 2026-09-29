package com.enterprise.openfinance.businessfinancialdata.infrastructure.cache;

import java.util.Optional;

/**
 * Cache of the last ETag computed for a transactions request signature (distributed, bounded TTL).
 * <p>
 * Contract: the controller always computes the ETag from the response, so this cache never decides a {@code 304}.
 * {@link #get} returns empty when the entry is absent or the cache is unavailable; {@link #put} is best-effort and is
 * skipped after a cache read in the same request that the cache could not serve, so a {@code /transactions} miss
 * during an outage costs one bounded timeout (HLD 15.3, HLD ADR-007). Implementations must not throw for cache-side
 * failures.
 */
public interface CorporateTransactionEtagCache {

    Optional<String> get(String requestSignature);

    void put(String requestSignature, String etag);
}
