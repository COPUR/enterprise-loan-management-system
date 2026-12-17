package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;

import java.time.LocalDate;
import java.util.Objects;

/**
 * LN-12: Authoritative completed payment record verified prior to early payoff settlement.
 */
public record VerifiedEarlyPayoffPayment(
    String paymentReference,
    LoanId loanId,
    CustomerId customerId,
    Money settledAmount,
    LocalDate settlementDate,
    boolean completed
) {
    public VerifiedEarlyPayoffPayment {
        Objects.requireNonNull(loanId, "Loan ID cannot be null");
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(settledAmount, "Settled amount cannot be null");
        Objects.requireNonNull(settlementDate, "Settlement date cannot be null");
    }
}
