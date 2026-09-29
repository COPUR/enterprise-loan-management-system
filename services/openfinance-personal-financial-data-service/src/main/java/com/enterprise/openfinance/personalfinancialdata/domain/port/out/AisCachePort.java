package com.enterprise.openfinance.personalfinancialdata.domain.port.out;

import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.model.BalanceSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Output port for the disposable AIS read cache (cache-aside).
 * <p>
 * Contract: the cache never decides the outcome of a read (HLD 6.5, 15.3, 19.2).
 * <ul>
 *     <li>{@code get*} returns {@link Optional#empty()} (a miss) when an entry is absent, expired or unreadable, or
 *     when the cache is unavailable; the caller then reads the authoritative read model and repopulates the cache.</li>
 *     <li>{@code put*} is best-effort: an entry that cannot be written is skipped, and so is the write that follows a
 *     {@code get*} for the same key that the cache could not serve, so a miss during an outage costs one bounded
 *     timeout.</li>
 *     <li>Implementations must not throw for cache-side failures (serialization, connection, timeout).</li>
 * </ul>
 */
public interface AisCachePort {

    Optional<List<AccountSnapshot>> getAccounts(String key, Instant now);

    void putAccounts(String key, List<AccountSnapshot> accounts, Instant expiresAt);

    Optional<List<BalanceSnapshot>> getBalances(String key, Instant now);

    void putBalances(String key, List<BalanceSnapshot> balances, Instant expiresAt);
}
