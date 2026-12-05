package com.amanahfi.payments.cbdc.domain;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

public final class CbdcMoneyFormat {

    private static final BigDecimal MINOR_MULTIPLIER = BigDecimal.valueOf(100);

    private CbdcMoneyFormat() {
    }

    public static BigInteger parseMinorUnits(String decimalAmount) {
        if (decimalAmount == null || decimalAmount.isBlank()) {
            throw new InvalidCbdcAmountException("Amount must not be blank");
        }
        try {
            BigDecimal parsed = new BigDecimal(decimalAmount.trim()).setScale(2, RoundingMode.UNNECESSARY);
            BigInteger minor = parsed.multiply(MINOR_MULTIPLIER).toBigIntegerExact();
            if (minor.signum() < 0) {
                throw new InvalidCbdcAmountException("Amount must not be negative");
            }
            return minor;
        } catch (ArithmeticException | NumberFormatException ex) {
            throw new InvalidCbdcAmountException("Invalid AED decimal amount: " + decimalAmount);
        }
    }

    public static BigInteger parsePositiveMinorUnits(String decimalAmount) {
        BigInteger minor = parseMinorUnits(decimalAmount);
        if (minor.signum() <= 0) {
            throw new InvalidCbdcAmountException("Transfer amount must be positive");
        }
        return minor;
    }

    public static String formatMinorUnits(BigInteger minorUnits) {
        if (minorUnits == null || minorUnits.signum() < 0) {
            throw new InvalidCbdcAmountException("minorUnits must be non-negative");
        }
        return new BigDecimal(minorUnits).divide(MINOR_MULTIPLIER, 2, RoundingMode.UNNECESSARY).toPlainString();
    }
}
