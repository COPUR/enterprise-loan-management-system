package com.enterprise.openfinance.paymentinitiation.domain.model;

import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentNotExecutableException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTransactionTest {

    @Test
    void shouldCompleteAnExecutablePaymentIdempotently() {
        Instant createdAt = Instant.parse("2026-08-02T10:00:00Z");
        PaymentTransaction payment = payment(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, createdAt);

        PaymentTransaction completed = payment.markExecutionCompleted(createdAt.plusSeconds(10));

        assertThat(completed.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_COMPLETED);
        assertThat(completed.updatedAt()).isEqualTo(createdAt.plusSeconds(10));
        assertThat(completed.markExecutionCompleted(createdAt.plusSeconds(20))).isSameAs(completed);
    }

    @Test
    void shouldRejectExecutionOfPendingOrRejectedWithDomainException() {
        Instant createdAt = Instant.parse("2026-08-02T10:00:00Z");

        for (PaymentStatus notExecutable : new PaymentStatus[]{PaymentStatus.PENDING, PaymentStatus.REJECTED}) {
            assertThatThrownBy(() -> payment(notExecutable, createdAt)
                    .markExecutionCompleted(createdAt.plusSeconds(1)))
                    .as("a business rejection, not a retryable state error: %s", notExecutable)
                    .isInstanceOf(PaymentNotExecutableException.class)
                    .hasMessageContaining("not ready for execution")
                    .hasMessageNotContaining("PAY-001");
        }
    }

    @Test
    void shouldRejectExecutionWithAnInvalidTimestamp() {
        Instant createdAt = Instant.parse("2026-08-02T10:00:00Z");

        assertThatThrownBy(() -> payment(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, createdAt)
                .markExecutionCompleted(createdAt.minusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> payment(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, createdAt)
                .markExecutionCompleted(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requiresFundsReservationOnlyWhenAcceptedInProcess() {
        Instant createdAt = Instant.parse("2026-08-02T10:00:00Z");

        assertThat(payment(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS, createdAt).requiresFundsReservation()).isTrue();
        assertThat(payment(PaymentStatus.PENDING, createdAt).requiresFundsReservation()).isFalse();
        assertThat(payment(PaymentStatus.REJECTED, createdAt).requiresFundsReservation()).isFalse();
        assertThat(payment(PaymentStatus.ACCEPTED_SETTLEMENT_COMPLETED, createdAt).requiresFundsReservation()).isFalse();
    }

    private static PaymentTransaction payment(PaymentStatus status, Instant createdAt) {
        return new PaymentTransaction(
                "PAY-1", "CONSENT-1", "TPP-1", "IDEMPOTENCY-1", status,
                "DEBTOR-1", "AE120001000000123456789", new BigDecimal("100.00"),
                "AED", null, createdAt, createdAt
        );
    }

    @Test
    void shouldCreateTransactionFromFactory() {
        PaymentInitiation initiation = new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        );

        PaymentTransaction transaction = PaymentTransaction.create(
                "CONS-001",
                "TPP-001",
                "IDEMP-001",
                PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS,
                initiation,
                Instant.parse("2026-02-09T10:00:00Z")
        );

        assertThat(transaction.paymentId()).startsWith("PAY-");
        assertThat(transaction.status()).isEqualTo(PaymentStatus.ACCEPTED_SETTLEMENT_IN_PROCESS);
        assertThat(transaction.amount()).isEqualByComparingTo("100.00");
        var submitted = transaction.submittedEvent();
        assertThat(submitted.paymentId()).isEqualTo(transaction.paymentId());
        assertThat(submitted.occurredAt()).isEqualTo(transaction.createdAt());
        assertThat(transaction.submittedEvent().eventId()).isEqualTo(submitted.eventId());
    }

    @Test
    void shouldRejectInvalidTransactionState() {
        Instant now = Instant.parse("2026-02-09T10:00:00Z");
        assertThatThrownBy(() -> new PaymentTransaction(
                " ",
                "CONS-001",
                "TPP-001",
                "IDEMP-001",
                PaymentStatus.PENDING,
                "ACC-DEBTOR-001",
                "AE120001000000123456789",
                new BigDecimal("100.00"),
                "AED",
                null,
                now,
                now
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("paymentId is required");

        assertThatThrownBy(() -> new PaymentTransaction(
                "PAY-001",
                "CONS-001",
                "TPP-001",
                "IDEMP-001",
                PaymentStatus.PENDING,
                "ACC-DEBTOR-001",
                "AE120001000000123456789",
                BigDecimal.ZERO,
                "AED",
                null,
                now,
                now
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("amount must be greater than zero");

        for (int invalidField = 1; invalidField <= 8; invalidField++) {
            int field = invalidField;
            assertThatThrownBy(() -> invalidPayment(field, now))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static PaymentTransaction invalidPayment(int invalidField, Instant now) {
        return new PaymentTransaction(
                "PAY-001",
                invalidField == 1 ? null : "CONS-001",
                invalidField == 2 ? null : "TPP-001",
                invalidField == 3 ? null : "IDEMP-001",
                invalidField == 4 ? null : PaymentStatus.PENDING,
                invalidField == 5 ? null : "ACC-DEBTOR-001",
                invalidField == 6 ? null : "AE120001000000123456789",
                new BigDecimal("100.00"),
                invalidField == 7 ? null : "AED",
                null,
                invalidField == 8 ? null : now,
                now
        );
    }
}
