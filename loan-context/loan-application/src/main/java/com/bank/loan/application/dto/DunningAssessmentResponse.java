package com.bank.loan.application.dto;

import com.bank.loan.domain.DunningAction;
import com.bank.loan.domain.DunningAssessment;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Application DTO representing collections/dunning assessment status for a loan (LN-13).
 */
public record DunningAssessmentResponse(
    String loanId,
    LocalDate assessmentDate,
    int overdueInstallmentCount,
    long daysPastDue,
    BigDecimal overdueAmount,
    String currency,
    String loanStatus,
    DunningAction action
) {
    public static DunningAssessmentResponse from(DunningAssessment assessment) {
        return new DunningAssessmentResponse(
            assessment.loanId().getValue(),
            assessment.assessmentDate(),
            assessment.overdueInstallmentCount(),
            assessment.daysPastDue(),
            assessment.overdueAmount().getAmount(),
            assessment.overdueAmount().getCurrency().getCurrencyCode(),
            assessment.loanStatus().name(),
            assessment.action()
        );
    }
}
