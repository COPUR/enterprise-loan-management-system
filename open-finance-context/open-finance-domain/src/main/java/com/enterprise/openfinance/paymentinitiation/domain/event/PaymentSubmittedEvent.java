package com.enterprise.openfinance.paymentinitiation.domain.event;

import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentStatus;
import com.enterprise.openfinance.paymentinitiation.domain.model.PaymentTransaction;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record PaymentSubmittedEvent(
        UUID eventId,
        String paymentId,
        String consentId,
        String tppId,
        PaymentStatus status,
        String debtorAccountId,
        String creditorAccountIdentification,
        BigDecimal amount,
        String currency,
        LocalDate requestedExecutionDate,
        Instant occurredAt
) {

    public static PaymentSubmittedEvent from(PaymentTransaction payment) {
        return new PaymentSubmittedEvent(
                stableEventId(payment.paymentId()),
                payment.paymentId(),
                payment.consentId(),
                payment.tppId(),
                payment.status(),
                payment.debtorAccountId(),
                payment.creditorAccountIdentification(),
                payment.amount(),
                payment.currency(),
                payment.requestedExecutionDate(),
                payment.createdAt()
        );
    }

    private static UUID stableEventId(String paymentId) {
        return UUID.nameUUIDFromBytes(
                ("PaymentSubmitted:" + paymentId).getBytes(StandardCharsets.UTF_8)
        );
    }
}
