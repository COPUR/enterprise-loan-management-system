package com.enterprise.openfinance.paymentinitiation.domain.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;

public record ExecutePaymentCommand(
        String paymentId,
        BigDecimal amount,
        String currency,
        Instant requestedAt
) {
    public ExecutePaymentCommand {
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("paymentId is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be greater than zero");
        }
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("currency is required");
        }
        if (requestedAt == null) {
            throw new IllegalArgumentException("requestedAt is required");
        }

        paymentId = paymentId.trim();
        amount = amount.stripTrailingZeros();
        currency = currency.trim().toUpperCase(Locale.ROOT);
    }
}
