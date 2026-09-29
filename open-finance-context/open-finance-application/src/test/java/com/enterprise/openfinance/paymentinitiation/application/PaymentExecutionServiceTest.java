package com.enterprise.openfinance.paymentinitiation.application;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentNotExecutableException;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentTransactionPort;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class PaymentExecutionServiceTest {

    private static final Instant CREATED_AT = Instant.parse("2026-08-02T10:00:00Z");
    private static final Instant REQUESTED_AT = CREATED_AT.plusSeconds(10);
    private static final Instant EXECUTED_AT = CREATED_AT.plusSeconds(30);
    private static final Clock EXECUTION_CLOCK = Clock.fixed(EXECUTED_AT, ZoneOffset.UTC);

    @Test
    void shouldCompleteAndPersistMatchingPayment() {
        PaymentTransactionPort repository = mock(PaymentTransactionPort.class);
        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.of(payment(
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS)));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        PaymentExecutionService service = new PaymentExecutionService(repository, EXECUTION_CLOCK);

        PaymentTransaction result = service.execute(command(new BigDecimal("100.00"), "AED"));

        assertThat(result.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_COMPLETED);
        verify(repository).save(result);
    }

    /** HLD 17: the completion time comes from the executing service's clock, not the producer's. */
    @Test
    void shouldStampCompletionWithExecutionClockNotCommandTime() {
        PaymentTransactionPort repository = mock(PaymentTransactionPort.class);
        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.of(payment(
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS)));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        PaymentExecutionService service = new PaymentExecutionService(repository, EXECUTION_CLOCK);

        PaymentTransaction result = service.execute(command(new BigDecimal("100.00"), "AED"));

        assertThat(result.updatedAt())
                .as("command.requestedAt() is producer time and stays a queue-delay input only")
                .isEqualTo(EXECUTED_AT)
                .isNotEqualTo(REQUESTED_AT);
    }

    @Test
    void shouldPropagateBusinessRejectionForNonExecutablePayment() {
        PaymentTransactionPort repository = mock(PaymentTransactionPort.class);
        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.of(payment(PaymentStatus.REJECTED)));
        PaymentExecutionService service = new PaymentExecutionService(repository, EXECUTION_CLOCK);

        assertThatThrownBy(() -> service.execute(command(new BigDecimal("100"), "AED")))
                .isInstanceOf(PaymentNotExecutableException.class);
        verify(repository, never()).save(any());
    }

    @Test
    void shouldTreatAlreadyCompletedPaymentAsSuccessfulNoOp() {
        PaymentTransactionPort repository = mock(PaymentTransactionPort.class);
        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.of(payment(
                PaymentStatus.ACCEPTED_SETTLEMENT_COMPLETED)));
        PaymentExecutionService service = new PaymentExecutionService(repository, EXECUTION_CLOCK);

        assertThat(service.execute(command(new BigDecimal("100"), "AED")).status())
                .isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_COMPLETED);
        verify(repository, never()).save(any());
    }

    @Test
    void shouldRejectMissingOrMismatchedPayments() {
        PaymentTransactionPort repository = mock(PaymentTransactionPort.class);
        PaymentExecutionService service = new PaymentExecutionService(repository, EXECUTION_CLOCK);

        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.execute(command(new BigDecimal("100"), "AED")))
                .isInstanceOf(IllegalStateException.class);

        when(repository.findByPaymentId("PAY-1")).thenReturn(Optional.of(payment(
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS)));
        assertThatThrownBy(() -> service.execute(command(new BigDecimal("101"), "AED")))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThatThrownBy(() -> service.execute(command(new BigDecimal("100"), "USD")))
                .isInstanceOf(PaymentExecutionContractException.class);
    }

    private static ExecutePaymentCommand command(BigDecimal amount, String currency) {
        return new ExecutePaymentCommand("PAY-1", amount, currency, REQUESTED_AT);
    }

    private static PaymentTransaction payment(PaymentStatus status) {
        return new PaymentTransaction(
                "PAY-1", "CONSENT-1", "TPP-1", "IDEMPOTENCY-1", status,
                "DEBTOR-1", "AE120001000000123456789", new BigDecimal("100"),
                "AED", null, CREATED_AT, CREATED_AT
        );
    }
}
