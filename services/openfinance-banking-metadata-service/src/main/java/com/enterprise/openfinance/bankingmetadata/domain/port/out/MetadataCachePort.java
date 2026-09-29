package com.enterprise.openfinance.bankingmetadata.domain.port.out;

import com.enterprise.openfinance.bankingmetadata.domain.model.AccountSchemeMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataItemResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataListResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.MetadataQueryResult;
import com.enterprise.openfinance.bankingmetadata.domain.model.PartyMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.StandingOrderMetadata;
import com.enterprise.openfinance.bankingmetadata.domain.model.TransactionMetadata;

import java.time.Instant;
import java.util.Optional;

/**
 * Output port for the disposable banking-metadata read cache (cache-aside).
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
public interface MetadataCachePort {

    Optional<MetadataQueryResult<TransactionMetadata>> getTransactions(String key, Instant now);

    void putTransactions(String key, MetadataQueryResult<TransactionMetadata> value, Instant expiresAt);

    Optional<MetadataListResult<PartyMetadata>> getParties(String key, Instant now);

    void putParties(String key, MetadataListResult<PartyMetadata> value, Instant expiresAt);

    Optional<MetadataItemResult<AccountSchemeMetadata>> getAccount(String key, Instant now);

    void putAccount(String key, MetadataItemResult<AccountSchemeMetadata> value, Instant expiresAt);

    Optional<MetadataQueryResult<StandingOrderMetadata>> getStandingOrders(String key, Instant now);

    void putStandingOrders(String key, MetadataQueryResult<StandingOrderMetadata> value, Instant expiresAt);
}
