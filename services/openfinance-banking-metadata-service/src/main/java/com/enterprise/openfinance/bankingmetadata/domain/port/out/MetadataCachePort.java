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
 * Contract: the cache never decides the outcome of a read. {@code get*} returns {@link Optional#empty()} (a miss)
 * when an entry is absent (including expired) or when the stored entry cannot be read back; the caller then reads
 * the authoritative read model and repopulates the cache.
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
