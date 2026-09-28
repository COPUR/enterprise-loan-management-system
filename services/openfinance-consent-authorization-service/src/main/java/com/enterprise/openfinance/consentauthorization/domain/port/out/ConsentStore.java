package com.enterprise.openfinance.consentauthorization.domain.port.out;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;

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

    List<Consent> findByCustomerId(String customerId);
}
