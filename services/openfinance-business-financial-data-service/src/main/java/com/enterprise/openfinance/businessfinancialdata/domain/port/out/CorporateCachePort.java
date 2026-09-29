package com.enterprise.openfinance.businessfinancialdata.domain.port.out;

import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateAccountListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateBalanceListResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporatePagedResult;
import com.enterprise.openfinance.businessfinancialdata.domain.model.CorporateTransactionSnapshot;

import java.time.Instant;
import java.util.Optional;

/**
 * Output port for the disposable corporate-treasury read cache (cache-aside).
 * <p>
 * Contract: the cache never decides the outcome of a read (HLD 6.5, 15.3, 19.2).
 * <ul>
 *     <li>{@code get*} returns {@link Optional#empty()} (a miss) when an entry is absent, expired or unreadable, or
 *     when the cache is unavailable; the caller then reads the authoritative read model and repopulates the cache.</li>
 *     <li>{@code put*} is best-effort: an entry that cannot be written is skipped, and so is the write that follows a
 *     {@code get*} for the same key that the cache could not serve. A request that misses during an outage thus pays
 *     one bounded timeout, in total: an implementation that shares the cache store with other request-path writes (in
 *     this service, the transactions ETag write) skips those too after such a miss.</li>
 *     <li>Implementations must not throw for cache-side failures (serialization, connection, timeout).</li>
 * </ul>
 */
public interface CorporateCachePort {

    Optional<CorporateAccountListResult> getAccounts(String key, Instant now);

    void putAccounts(String key, CorporateAccountListResult value, Instant expiresAt);

    Optional<CorporateBalanceListResult> getBalances(String key, Instant now);

    void putBalances(String key, CorporateBalanceListResult value, Instant expiresAt);

    Optional<CorporatePagedResult<CorporateTransactionSnapshot>> getTransactions(String key, Instant now);

    void putTransactions(String key, CorporatePagedResult<CorporateTransactionSnapshot> value, Instant expiresAt);
}
