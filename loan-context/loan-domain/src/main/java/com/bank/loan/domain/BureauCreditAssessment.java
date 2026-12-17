package com.bank.loan.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable snapshot of an external KKB/Findeks bureau credit assessment.
 */
public record BureauCreditAssessment(
    BureauProvider provider,
    String consentReference,
    int score,
    BureauRiskTier riskTier,
    Instant scoredAt
) {
    public BureauCreditAssessment {
        Objects.requireNonNull(provider, "Bureau provider cannot be null");
        if (consentReference == null || consentReference.isBlank()) {
            throw new IllegalArgumentException("Consent reference cannot be blank");
        }
        consentReference = consentReference.trim();
        BureauRiskTier derivedTier = BureauRiskTier.fromScore(score);
        if (riskTier == null) {
            riskTier = derivedTier;
        } else if (riskTier != derivedTier) {
            throw new IllegalArgumentException("Risk tier " + riskTier + " does not match score " + score);
        }
        scoredAt = scoredAt != null ? scoredAt : Instant.now();
    }
}
