package com.enterprise.openfinance.personalfinancialdata.domain.port.out;

import com.enterprise.openfinance.personalfinancialdata.domain.model.AccountSnapshot;
import com.enterprise.openfinance.personalfinancialdata.domain.model.BalanceSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Output port for the disposable AIS read cache (cache-aside).
 * <p>
 * Contract: the cache never decides the outcome of a read. {@code get*} returns {@link Optional#empty()} (a miss)
 * when an entry is absent (including expired) or when the stored entry cannot be read back; the caller then reads
 * the authoritative read model and repopulates the cache.
 */
public interface AisCachePort {

    Optional<List<AccountSnapshot>> getAccounts(String key, Instant now);

    void putAccounts(String key, List<AccountSnapshot> accounts, Instant expiresAt);

    Optional<List<BalanceSnapshot>> getBalances(String key, Instant now);

    void putBalances(String key, List<BalanceSnapshot> balances, Instant expiresAt);
}
