package com.bank.loan.application;

import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.VerifiedEarlyPayoffPayment;
import com.bank.shared.kernel.domain.CustomerId;

import java.util.Optional;

/**
 * Port interface for verifying settled early payoff payment records and enforcing single-use consumption.
 */
public interface EarlyPayoffPaymentVerificationService {

    /**
     * Look up a completed, unconsumed payment matching the reference, loan, and customer.
     */
    Optional<VerifiedEarlyPayoffPayment> findCompletedPayment(
        String paymentReference,
        LoanId loanId,
        CustomerId customerId
    );

    /**
     * Mark a verified payment reference as consumed for early payoff settlement to prevent replay.
     */
    void markPaymentConsumed(String paymentReference, LoanId loanId);
}
