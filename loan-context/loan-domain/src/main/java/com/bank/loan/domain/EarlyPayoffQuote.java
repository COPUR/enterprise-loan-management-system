package com.bank.loan.domain;

import com.bank.shared.kernel.domain.Money;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable early payoff quote computed for a payable loan as of a specific settlement date.
 */
public record EarlyPayoffQuote(
    LoanId loanId,
    LocalDate quoteDate,
    LocalDate validUntil,
    Money outstandingPrincipal,
    Money accruedInterest,
    Money earlySettlementFee,
    Money totalPayoffAmount,
    Money projectedInterestSavings
) {
    public EarlyPayoffQuote {
        Objects.requireNonNull(loanId, "Loan ID cannot be null");
        Objects.requireNonNull(quoteDate, "Quote date cannot be null");
        Objects.requireNonNull(validUntil, "Valid-until date cannot be null");
        Objects.requireNonNull(outstandingPrincipal, "Outstanding principal cannot be null");
        Objects.requireNonNull(accruedInterest, "Accrued interest cannot be null");
        Objects.requireNonNull(earlySettlementFee, "Early settlement fee cannot be null");
        Objects.requireNonNull(totalPayoffAmount, "Total payoff amount cannot be null");
        Objects.requireNonNull(projectedInterestSavings, "Projected interest savings cannot be null");
    }
}
