package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface EventOutboxJpaRepository extends JpaRepository<EventOutboxEntity, UUID> {
}
