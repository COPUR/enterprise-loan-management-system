package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentInitiation;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxEntity;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxJpaRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class TransactionalOutboxPaymentEventAdapterTest {

    @Test
    void shouldWriteVersionedContractAndTraceMetadata() {
        EventOutboxJpaRepository repository = mock(EventOutboxJpaRepository.class);
        TransactionalOutboxPaymentEventAdapter adapter = new TransactionalOutboxPaymentEventAdapter(
                repository,
                transaction -> new OutboxEventMetadata("tenant-1", "corr-1", "cause-1", "trace-1")
        );
        PaymentTransaction payment = payment();
        var submitted = payment.submittedEvent();

        adapter.publishSubmitted(submitted);

        ArgumentCaptor<EventOutboxEntity> captor = ArgumentCaptor.forClass(EventOutboxEntity.class);
        verify(repository).saveAndFlush(captor.capture());
        EventOutboxEntity event = captor.getValue();
        assertThat(event.getId()).isEqualTo(event.getIdempotencyKey());
        assertThat(event.getId()).isEqualTo(submitted.eventId());
        assertThat(event.getAggregateType()).isEqualTo("payment");
        assertThat(event.getAggregateId()).isEqualTo(payment.paymentId());
        assertThat(event.getEventType()).isEqualTo("PaymentSubmitted");
        assertThat(event.getContractName()).isEqualTo("openfinance.payment-submitted");
        assertThat(event.getContractVersion()).isEqualTo("1");
        assertThat(event.getPayload()).containsEntry(
                "creditorAccountIdentification",
                "AE120001000000123456789"
        );
        assertThat(event.getTenantId()).isEqualTo("tenant-1");
        assertThat(event.getCorrelationId()).isEqualTo("corr-1");
        assertThat(event.getTraceparent()).isEqualTo("trace-1");
    }

    @Test
    void shouldTreatARepeatedPaymentEventAsAnIdempotentNoOp() {
        EventOutboxJpaRepository repository = mock(EventOutboxJpaRepository.class);
        PaymentTransaction payment = payment();
        when(repository.existsById(payment.submittedEvent().eventId()))
                .thenReturn(true);
        TransactionalOutboxPaymentEventAdapter adapter = new TransactionalOutboxPaymentEventAdapter(
                repository,
                transaction -> new OutboxEventMetadata("tenant-1", "corr-1", null, null)
        );

        adapter.publishSubmitted(payment.submittedEvent());

        verify(repository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any());
    }

    private static PaymentTransaction payment() {
        Instant now = Instant.parse("2026-08-02T10:00:00Z");
        PaymentInitiation initiation = new PaymentInitiation(
                "instruction-1", "end-to-end-1", "debtor-1", new BigDecimal("100.00"),
                "AED", "IBAN", "AE120001000000123456789", "Private Person", null
        );
        return PaymentTransaction.create(
                "consent-1", "tpp-1", "key-1",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, initiation, now
        );
    }
}
