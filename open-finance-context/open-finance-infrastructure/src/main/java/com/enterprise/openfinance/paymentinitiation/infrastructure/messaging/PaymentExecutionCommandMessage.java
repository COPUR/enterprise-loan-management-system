package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

public record PaymentExecutionCommandMessage(
        UUID eventId,
        String paymentId,
        BigDecimal amount,
        String currency,
        Instant requestedAt,
        String traceparent
) {
    public PaymentExecutionCommandMessage {
        if (eventId == null) {
            throw new PaymentExecutionContractException("eventId is required");
        }
        if (paymentId == null || paymentId.isBlank()) {
            throw new PaymentExecutionContractException("paymentId is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new PaymentExecutionContractException("amount must be greater than zero");
        }
        if (currency == null || currency.isBlank()) {
            throw new PaymentExecutionContractException("currency is required");
        }
        if (requestedAt == null) {
            throw new PaymentExecutionContractException("requestedAt is required");
        }

        paymentId = paymentId.trim();
        amount = amount.stripTrailingZeros();
        currency = currency.trim().toUpperCase(Locale.ROOT);
        traceparent = normalizeOptional(traceparent);
    }

    public ExecutePaymentCommand toCommand() {
        return new ExecutePaymentCommand(paymentId, amount, currency, requestedAt);
    }

    private static String normalizeOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
