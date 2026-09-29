package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class JpaPaymentTransactionAdapter implements PaymentTransactionPort {

    private final PaymentTransactionJpaRepository repository;

    public JpaPaymentTransactionAdapter(PaymentTransactionJpaRepository repository) {
        this.repository = repository;
    }

    /**
     * Flushes inside the adapter so a duplicate (tpp_id, idempotency_key) surfaces here, where it
     * is translated into an idempotency conflict, instead of at commit as an unexpected error.
     */
    @Override
    public PaymentTransaction save(PaymentTransaction transaction) {
        try {
            return repository.saveAndFlush(PaymentTransactionJpaEntity.fromDomain(transaction)).toDomain();
        } catch (DataIntegrityViolationException exception) {
            throw IdempotencyBindingConflict.translate(exception);
        }
    }

    @Override
    public Optional<PaymentTransaction> findByPaymentId(String paymentId) {
        return repository.findById(paymentId).map(PaymentTransactionJpaEntity::toDomain);
    }
}
