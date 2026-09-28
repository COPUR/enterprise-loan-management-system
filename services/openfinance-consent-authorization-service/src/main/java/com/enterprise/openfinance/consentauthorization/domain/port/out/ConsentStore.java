package com.enterprise.openfinance.consentauthorization.domain.port.out;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConsentStore {

    Consent save(Consent consent);

    Optional<Consent> findById(String consentId);

    /**
     * Loads the consent for a state change and holds its row lock until the transaction ends, so concurrent
     * commands on the same consent (authorize, revoke, the expiry sweep) run one after another. Must be called
     * inside a transaction.
     */
    Optional<Consent> findByIdForUpdate(String consentId);

    /**
     * Loads the consent for a decision that must stay true until the transaction ends (token issuance): the returned
     * state cannot be changed by another transaction before the caller's transaction ends, so a concurrent revoke
     * waits for the caller, or the caller waits for the revoke and then sees it. Must be called inside a transaction.
     */
    Optional<Consent> findByIdForShare(String consentId);

    /**
     * Claims the pending or authorized consent whose expiry is earliest and not after {@code now}, skipping consents
     * that another transaction holds (a concurrent sweep, authorize or revoke). The claim is a row lock that lasts
     * until the caller's transaction ends, so concurrent callers never receive the same consent. Must be called
     * inside a transaction.
     */
    Optional<Consent> claimNextDueForExpiry(Instant now);

    List<Consent> findByCustomerId(String customerId);
}
