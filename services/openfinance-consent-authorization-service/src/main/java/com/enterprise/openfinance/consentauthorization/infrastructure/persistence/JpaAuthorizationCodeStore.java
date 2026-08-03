package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import com.enterprise.openfinance.consentauthorization.domain.model.AuthorizationCodeGrant;
import com.enterprise.openfinance.consentauthorization.domain.port.out.AuthorizationCodeStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@ConditionalOnProperty(
        prefix = "openfinance.consent.persistence",
        name = "mode",
        havingValue = "database",
        matchIfMissing = true)
public class JpaAuthorizationCodeStore implements AuthorizationCodeStore {

    private final AuthorizationCodeGrantJpaRepository repository;

    public JpaAuthorizationCodeStore(AuthorizationCodeGrantJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public AuthorizationCodeGrant save(AuthorizationCodeGrant grant) {
        AuthorizationCodeGrantJpaEntity entity = repository.findById(grant.getCode())
                .orElseGet(() -> AuthorizationCodeGrantJpaEntity.fromDomain(grant));
        entity.merge(grant);
        return repository.save(entity).toDomain();
    }

    @Override
    public Optional<AuthorizationCodeGrant> findByCode(String code) {
        return repository.findById(code).map(AuthorizationCodeGrantJpaEntity::toDomain);
    }

    @Override
    public Optional<AuthorizationCodeGrant> findByCodeForUpdate(String code) {
        return repository.findByCodeForUpdate(code).map(AuthorizationCodeGrantJpaEntity::toDomain);
    }
}
