package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class JpaPaymentTransactionAdapterTest {

    @Test
    void shouldRoundTripBetweenDomainAndJpaEntity() {
        PaymentTransaction payment = payment();

        PaymentTransactionJpaEntity entity = PaymentTransactionJpaEntity.fromDomain(payment);

        assertThat(entity.getPaymentId()).isEqualTo(payment.paymentId());
        assertThat(entity.toDomain()).usingRecursiveComparison().isEqualTo(payment);
    }

    @Test
    void shouldDelegateSaveAndQueriesToRepository() {
        PaymentTransactionJpaRepository repository = mock(PaymentTransactionJpaRepository.class);
        JpaPaymentTransactionAdapter adapter = new JpaPaymentTransactionAdapter(repository);
        PaymentTransaction payment = payment();
        PaymentTransactionJpaEntity entity = PaymentTransactionJpaEntity.fromDomain(payment);
        when(repository.save(any(PaymentTransactionJpaEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.findById(payment.paymentId())).thenReturn(Optional.of(entity));
        when(repository.findById("missing")).thenReturn(Optional.empty());

        assertThat(adapter.save(payment)).usingRecursiveComparison().isEqualTo(payment);
        assertThat(adapter.findByPaymentId(payment.paymentId())).contains(payment);
        assertThat(adapter.findByPaymentId("missing")).isEmpty();
        verify(repository).save(any(PaymentTransactionJpaEntity.class));
    }

    private static PaymentTransaction payment() {
        Instant createdAt = Instant.parse("2026-08-02T09:00:00Z");
        return new PaymentTransaction(
                "PAY-1",
                "CONSENT-1",
                "TPP-1",
                "IDEMPOTENCY-1",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                "DEBTOR-1",
                "AE120001000000123456789",
                new BigDecimal("100.0000"),
                "AED",
                LocalDate.parse("2026-08-03"),
                createdAt,
                createdAt.plusSeconds(1)
        );
    }
}
