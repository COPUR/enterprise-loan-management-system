package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentTransactionJpaRepository extends JpaRepository<PaymentTransactionJpaEntity, String> {
}
