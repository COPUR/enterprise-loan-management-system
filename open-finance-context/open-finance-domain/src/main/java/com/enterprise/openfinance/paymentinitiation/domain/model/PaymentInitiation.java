package com.enterprise.openfinance.paymentinitiation.domain.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

/**
 * A TPP's payment instruction. The instructed amount must be exactly representable in the
 * authoritative payment_transaction.amount column, NUMERIC(19,4): at most 4 decimal places and at
 * most 15 integer digits once trailing zeros are removed. Any other amount is rejected, never
 * rounded, so the stored row, the published PaymentSubmitted fact and a funds hold always carry the
 * same number (HLD 7.1, UAE-C05).
 */
public record PaymentInitiation(
        String instructionIdentification,
        String endToEndIdentification,
        String debtorAccountId,
        BigDecimal instructedAmount,
        String currency,
        String creditorAccountScheme,
        String creditorAccountIdentification,
        String creditorName,
        LocalDate requestedExecutionDate
) {
    /** payment_transaction.amount NUMERIC(19,4): 4 decimal places and 19 - 4 = 15 integer digits. */
    private static final int MAX_AMOUNT_SCALE = 4;
    private static final int MAX_AMOUNT_INTEGER_DIGITS = 15;

    public PaymentInitiation {
        if (isBlank(instructionIdentification)) {
            throw new IllegalArgumentException("instructionIdentification is required");
        }
        if (isBlank(endToEndIdentification)) {
            throw new IllegalArgumentException("endToEndIdentification is required");
        }
        if (isBlank(debtorAccountId)) {
            throw new IllegalArgumentException("debtorAccountId is required");
        }
        if (instructedAmount == null || instructedAmount.signum() <= 0) {
            throw new IllegalArgumentException("instructedAmount must be greater than zero");
        }
        requireAuthoritativeAmountPrecision(instructedAmount);
        if (isBlank(currency)) {
            throw new IllegalArgumentException("currency is required");
        }
        if (isBlank(creditorAccountScheme)) {
            throw new IllegalArgumentException("creditorAccountScheme is required");
        }
        if (isBlank(creditorAccountIdentification)) {
            throw new IllegalArgumentException("creditorAccountIdentification is required");
        }
        if (isBlank(creditorName)) {
            throw new IllegalArgumentException("creditorName is required");
        }

        instructionIdentification = instructionIdentification.trim();
        endToEndIdentification = endToEndIdentification.trim();
        debtorAccountId = debtorAccountId.trim();
        instructedAmount = instructedAmount.stripTrailingZeros();
        currency = currency.trim().toUpperCase(Locale.ROOT);
        creditorAccountScheme = creditorAccountScheme.trim().toUpperCase(Locale.ROOT);
        creditorAccountIdentification = creditorAccountIdentification.trim().replace(" ", "");
        creditorName = creditorName.trim();
    }

    private static void requireAuthoritativeAmountPrecision(BigDecimal amount) {
        BigDecimal normalized = amount.stripTrailingZeros();
        if (normalized.scale() > MAX_AMOUNT_SCALE) {
            throw new IllegalArgumentException("instructedAmount must have at most 4 decimal places");
        }
        if (normalized.precision() - normalized.scale() > MAX_AMOUNT_INTEGER_DIGITS) {
            throw new IllegalArgumentException("instructedAmount must have at most 15 integer digits");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
