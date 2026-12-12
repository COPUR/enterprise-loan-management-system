package com.bank.loan.domain;

import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Shared annuity PMT and borrowing-capacity math helpers for the Loan bounded context.
 */
public final class LoanPaymentCalculator {

    private static final MathContext CALC_CONTEXT = MathContext.DECIMAL128;

    private LoanPaymentCalculator() {
    }

    public static Money calculateMonthlyPayment(Money principal, InterestRate annualRate, LoanTerm term) {
        Objects.requireNonNull(principal, "Principal cannot be null");
        Objects.requireNonNull(annualRate, "Annual rate cannot be null");
        Objects.requireNonNull(term, "Term cannot be null");

        int months = term.getMonths();
        BigDecimal payment = calculateMonthlyPaymentAmount(
            principal.getAmount(),
            annualRate.isZero() ? BigDecimal.ZERO : annualRate.getMonthlyRate(),
            months
        );
        return Money.of(payment, principal.getCurrency());
    }

    public static BigDecimal calculateMonthlyPaymentAmount(
            BigDecimal principalAmount,
            BigDecimal monthlyRate,
            int numberOfPayments) {
        Objects.requireNonNull(principalAmount, "Principal amount cannot be null");
        Objects.requireNonNull(monthlyRate, "Monthly rate cannot be null");
        if (numberOfPayments <= 0) {
            throw new IllegalArgumentException("Number of payments must be positive");
        }
        if (monthlyRate.compareTo(BigDecimal.ZERO) == 0) {
            return principalAmount.divide(BigDecimal.valueOf(numberOfPayments), 2, RoundingMode.HALF_UP);
        }

        // PMT = P * [r(1+r)^n] / [(1+r)^n - 1] using bounded DECIMAL128 precision.
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate, CALC_CONTEXT);
        BigDecimal onePlusRPowerN = onePlusR.pow(numberOfPayments, CALC_CONTEXT);
        BigDecimal numerator = principalAmount.multiply(monthlyRate, CALC_CONTEXT).multiply(onePlusRPowerN, CALC_CONTEXT);
        BigDecimal denominator = onePlusRPowerN.subtract(BigDecimal.ONE, CALC_CONTEXT);
        return numerator.divide(denominator, 2, RoundingMode.HALF_UP);
    }

    /**
     * Inverse annuity PMT formula: maximum principal affordable for a monthly payment budget.
     */
    public static BigDecimal calculateMaxPrincipalFromMonthlyPayment(
            BigDecimal maxMonthlyPayment,
            InterestRate annualRate,
            int numberOfPayments) {
        Objects.requireNonNull(maxMonthlyPayment, "Monthly payment cannot be null");
        Objects.requireNonNull(annualRate, "Annual rate cannot be null");
        if (numberOfPayments <= 0 || maxMonthlyPayment.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ZERO;
        }
        if (annualRate.isZero()) {
            return maxMonthlyPayment.multiply(BigDecimal.valueOf(numberOfPayments))
                .setScale(0, RoundingMode.FLOOR);
        }

        BigDecimal monthlyRate = annualRate.getMonthlyRate();
        BigDecimal onePlusR = BigDecimal.ONE.add(monthlyRate, CALC_CONTEXT);
        BigDecimal onePlusRPowerN = onePlusR.pow(numberOfPayments, CALC_CONTEXT);
        BigDecimal presentValueFactor = onePlusRPowerN.subtract(BigDecimal.ONE, CALC_CONTEXT)
            .divide(monthlyRate.multiply(onePlusRPowerN, CALC_CONTEXT), CALC_CONTEXT);
        return maxMonthlyPayment.multiply(presentValueFactor, CALC_CONTEXT)
            .setScale(0, RoundingMode.FLOOR);
    }
}
