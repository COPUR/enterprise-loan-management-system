package com.bank.loan.domain;

import com.bank.shared.kernel.domain.Money;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Snapshot of a loan's overdue dunning posture as of a specific assessment date (LN-13).
 */
public record DunningAssessment(
    LoanId loanId,
    LocalDate assessmentDate,
    int overdueInstallmentCount,
    long daysPastDue,
    Money overdueAmount,
    LoanStatus loanStatus,
    DunningAction action
) {
    public DunningAssessment {
        Objects.requireNonNull(loanId, "Loan ID cannot be null");
        Objects.requireNonNull(assessmentDate, "Assessment date cannot be null");
        Objects.requireNonNull(overdueAmount, "Overdue amount cannot be null");
        Objects.requireNonNull(loanStatus, "Loan status cannot be null");
    }
}
