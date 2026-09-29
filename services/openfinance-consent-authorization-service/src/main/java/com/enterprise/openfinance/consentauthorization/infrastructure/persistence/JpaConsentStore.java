package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(
        prefix = "openfinance.consent.persistence",
        name = "mode",
        havingValue = "database",
        matchIfMissing = true)
public class JpaConsentStore implements ConsentStore {

    private final ConsentJpaRepository repository;

    public JpaConsentStore(ConsentJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Consent save(Consent consent) {
        ConsentJpaEntity entity = repository.findById(consent.getConsentId())
                .orElseGet(() -> ConsentJpaEntity.fromDomain(consent));
        entity.merge(consent);
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<Consent> findById(String consentId) {
        return repository.findById(consentId).map(ConsentJpaEntity::toDomain);
    }

    @Override
    public Optional<Consent> findByIdForUpdate(String consentId) {
        return repository.findByIdForUpdate(consentId).map(ConsentJpaEntity::toDomain);
    }

    @Override
    public Optional<Consent> findByIdForShare(String consentId) {
        return repository.findByIdForShare(consentId).map(ConsentJpaEntity::toDomain);
    }

    /**
     * Loads the claimed row in the same transaction; it is already locked by the claim.
     */
    @Override
    public Optional<Consent> claimNextDueForExpiry(Instant now) {
        return repository.claimNextDueConsentId(now)
                .flatMap(repository::findById)
                .map(ConsentJpaEntity::toDomain);
    }

    @Override
    public List<Consent> findByCustomerId(String customerId) {
        return repository.findByCustomerIdOrderByCreatedAtDesc(customerId).stream()
                .map(ConsentJpaEntity::toDomain)
                .toList();
    }
}
