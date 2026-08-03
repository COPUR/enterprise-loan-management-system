package com.enterprise.openfinance.consentauthorization.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface ConsentJpaRepository extends JpaRepository<ConsentJpaEntity, String> {

    List<ConsentJpaEntity> findByCustomerIdOrderByCreatedAtDesc(String customerId);
}
