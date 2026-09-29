package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnPersistenceMode;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PersistenceMode;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Repository
@ConditionalOnPersistenceMode(PersistenceMode.MEMORY)
public class InMemoryPaymentTransactionAdapter implements PaymentTransactionPort {

    private final Map<String, PaymentTransaction> data = new ConcurrentHashMap<>();

    @Override
    public PaymentTransaction save(PaymentTransaction transaction) {
        data.put(transaction.paymentId(), transaction);
        return transaction;
    }

    @Override
    public Optional<PaymentTransaction> findByPaymentId(String paymentId) {
        return Optional.ofNullable(data.get(paymentId));
    }
}
