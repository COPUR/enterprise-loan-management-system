package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class JpaPaymentTransactionAdapter implements PaymentTransactionPort {

    private final PaymentTransactionJpaRepository repository;

    public JpaPaymentTransactionAdapter(PaymentTransactionJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public PaymentTransaction save(PaymentTransaction transaction) {
        return repository.save(PaymentTransactionJpaEntity.fromDomain(transaction)).toDomain();
    }

    @Override
    public Optional<PaymentTransaction> findByPaymentId(String paymentId) {
        return repository.findById(paymentId).map(PaymentTransactionJpaEntity::toDomain);
    }
}
