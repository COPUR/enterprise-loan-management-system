package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanBureauScoringTest {

    @Test
    void recordBureauCreditScoreShouldRecordAssessmentAndEmitScoredEventWhenConsentGranted() {
        Loan loan = Loan.create(
            LoanId.of("LOAN-LN10-001"),
            CustomerId.of("CUST-LN10-001"),
            Money.aed(new BigDecimal("25000.00")),
            InterestRate.of(new BigDecimal("6.5")),
            LoanTerm.ofMonths(24)
        );
        Instant scoredAt = Instant.parse("2026-12-15T07:55:00Z");

        BureauCreditAssessment assessment = loan.recordBureauCreditScore(
            BureauProvider.FINDEKS,
            "CONSENT-LN10-991",
            true,
            1620,
            scoredAt
        );

        assertThat(assessment.provider()).isEqualTo(BureauProvider.FINDEKS);
        assertThat(assessment.consentReference()).isEqualTo("CONSENT-LN10-991");
        assertThat(assessment.score()).isEqualTo(1620);
        assertThat(assessment.riskTier()).isEqualTo(BureauRiskTier.EXCELLENT);
        assertThat(assessment.scoredAt()).isEqualTo(scoredAt);
        assertThat(loan.getLatestBureauAssessment()).isEqualTo(assessment);
        assertThat(loan.getDomainEvents())
            .filteredOn(LoanBureauCreditScoredEvent.class::isInstance)
            .map(LoanBureauCreditScoredEvent.class::cast)
            .singleElement()
            .satisfies(event -> {
                assertThat(event.getEventId()).isNotBlank();
                assertThat(event.getOccurredOn()).isNotNull();
                assertThat(event.getLoanId()).isEqualTo(LoanId.of("LOAN-LN10-001"));
                assertThat(event.getCustomerId()).isEqualTo(CustomerId.of("CUST-LN10-001"));
                assertThat(event.getBureauProvider()).isEqualTo(BureauProvider.FINDEKS);
                assertThat(event.getConsentReference()).isEqualTo("CONSENT-LN10-991");
                assertThat(event.getScore()).isEqualTo(1620);
                assertThat(event.getRiskTier()).isEqualTo(BureauRiskTier.EXCELLENT);
            });
    }

    @Test
    void recordBureauCreditScoreShouldFailClosedWhenConsentMissingOrRevoked() {
        Loan loan = Loan.create(
            LoanId.of("LOAN-LN10-002"),
            CustomerId.of("CUST-LN10-002"),
            Money.aed(new BigDecimal("15000.00")),
            InterestRate.of(new BigDecimal("7.0")),
            LoanTerm.ofMonths(12)
        );

        assertThatThrownBy(() -> loan.recordBureauCreditScore(
            BureauProvider.KKB,
            "CONSENT-LN10-000",
            false,
            1450,
            Instant.parse("2026-12-15T07:55:00Z")
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("consent");

        assertThatThrownBy(() -> loan.recordBureauCreditScore(
            BureauProvider.KKB,
            "   ",
            true,
            1450,
            Instant.parse("2026-12-15T07:55:00Z")
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Consent reference");
    }

    @Test
    void bureauRiskTierShouldClassifyScoresAcrossFindeksKkbBounds() {
        assertThat(BureauRiskTier.fromScore(1900)).isEqualTo(BureauRiskTier.EXCELLENT);
        assertThat(BureauRiskTier.fromScore(1500)).isEqualTo(BureauRiskTier.EXCELLENT);
        assertThat(BureauRiskTier.fromScore(1499)).isEqualTo(BureauRiskTier.GOOD);
        assertThat(BureauRiskTier.fromScore(1100)).isEqualTo(BureauRiskTier.GOOD);
        assertThat(BureauRiskTier.fromScore(1099)).isEqualTo(BureauRiskTier.FAIR);
        assertThat(BureauRiskTier.fromScore(800)).isEqualTo(BureauRiskTier.FAIR);
        assertThat(BureauRiskTier.fromScore(799)).isEqualTo(BureauRiskTier.POOR);
        assertThat(BureauRiskTier.fromScore(1)).isEqualTo(BureauRiskTier.POOR);

        assertThatThrownBy(() -> BureauRiskTier.fromScore(0))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BureauRiskTier.fromScore(1901))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
