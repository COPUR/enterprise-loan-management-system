package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ConsentOutboxJpaRepository extends JpaRepository<ConsentOutboxJpaEntity, UUID> {
}
