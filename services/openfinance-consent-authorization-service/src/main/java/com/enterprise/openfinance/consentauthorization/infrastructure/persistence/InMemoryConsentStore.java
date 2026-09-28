package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentStatus;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@Profile({"local", "test"})
@ConditionalOnProperty(prefix = "openfinance.consent.persistence", name = "mode", havingValue = "inmemory")
public class InMemoryConsentStore implements ConsentStore {

    private final ConcurrentHashMap<String, Consent> store = new ConcurrentHashMap<>();

    @Override
    public Consent save(Consent consent) {
        store.put(consent.getConsentId(), consent);
        return consent;
    }

    @Override
    public Optional<Consent> findById(String consentId) {
        return Optional.ofNullable(store.get(consentId));
    }

    /**
     * No row lock in memory; this adapter serves single-instance local and test runs only.
     */
    @Override
    public Optional<Consent> findByIdForUpdate(String consentId) {
        return findById(consentId);
    }

    /**
     * No row lock in memory; see {@link #findByIdForUpdate(String)}.
     */
    @Override
    public Optional<Consent> findByIdForShare(String consentId) {
        return findById(consentId);
    }

    /**
     * The earliest due consent; without row locks, see {@link #findByIdForUpdate(String)}.
     */
    @Override
    public Optional<Consent> claimNextDueForExpiry(Instant now) {
        return store.values().stream()
                .filter(consent -> consent.getStatus() == ConsentStatus.PENDING
                        || consent.getStatus() == ConsentStatus.AUTHORIZED)
                .filter(consent -> consent.isExpired(now))
                .min(Comparator.comparing(Consent::getExpiresAt));
    }

    @Override
    public List<Consent> findByCustomerId(String customerId) {
        List<Consent> result = new ArrayList<>();
        for (Consent consent : store.values()) {
            if (customerId.equals(consent.getCustomerId())) {
                result.add(consent);
            }
        }
        return result;
    }
}
