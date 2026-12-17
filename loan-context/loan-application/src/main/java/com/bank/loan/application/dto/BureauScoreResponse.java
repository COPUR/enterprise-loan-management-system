package com.bank.loan.application.dto;

import com.bank.loan.domain.BureauCreditAssessment;
import com.bank.loan.domain.Loan;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable DTO representing a consented KKB/Findeks credit bureau score evaluation.
 */
public record BureauScoreResponse(
    String loanId,
    String customerId,
    String bureauProvider,
    String consentReference,
    int score,
    String riskTier,
    Instant scoredAt
) {

    public static BureauScoreResponse from(Loan loan, BureauCreditAssessment assessment) {
        Objects.requireNonNull(loan, "Loan cannot be null");
        Objects.requireNonNull(assessment, "Bureau assessment cannot be null");
        return new BureauScoreResponse(
            loan.getId().getValue(),
            loan.getCustomerId().getValue(),
            assessment.provider().name(),
            assessment.consentReference(),
            assessment.score(),
            assessment.riskTier().name(),
            assessment.scoredAt()
        );
    }
}
