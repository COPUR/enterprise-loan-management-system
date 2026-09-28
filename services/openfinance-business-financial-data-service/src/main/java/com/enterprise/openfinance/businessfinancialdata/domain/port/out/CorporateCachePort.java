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
 * Contract: the cache never decides the outcome of a read. {@code get*} returns {@link Optional#empty()} (a miss)
 * when an entry is absent (including expired) or when the stored entry cannot be read back; the caller then reads
 * the authoritative read model and repopulates the cache.
 */
public interface CorporateCachePort {

    Optional<CorporateAccountListResult> getAccounts(String key, Instant now);

    void putAccounts(String key, CorporateAccountListResult value, Instant expiresAt);

    Optional<CorporateBalanceListResult> getBalances(String key, Instant now);

    void putBalances(String key, CorporateBalanceListResult value, Instant expiresAt);

    Optional<CorporatePagedResult<CorporateTransactionSnapshot>> getTransactions(String key, Instant now);

    void putTransactions(String key, CorporatePagedResult<CorporateTransactionSnapshot> value, Instant expiresAt);
}
