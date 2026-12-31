package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event raised when a KKB/Findeks bureau credit score is recorded for a loan.
 */
public class LoanBureauCreditScoredEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final BureauProvider bureauProvider;
    private final String consentReference;
    private final int score;
    private final BureauRiskTier riskTier;
    private final Instant occurredOn;

    public LoanBureauCreditScoredEvent(
        LoanId loanId,
        CustomerId customerId,
        BureauProvider bureauProvider,
        String consentReference,
        int score,
        BureauRiskTier riskTier
    ) {
        this.eventId = UUID.randomUUID().toString();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.bureauProvider = Objects.requireNonNull(bureauProvider, "Bureau provider cannot be null");
        if (consentReference == null || consentReference.isBlank()) {
            throw new IllegalArgumentException("Consent reference cannot be blank");
        }
        this.consentReference = consentReference.trim();
        this.riskTier = Objects.requireNonNull(riskTier, "Risk tier cannot be null");
        BureauRiskTier.fromScore(score);
        this.score = score;
        this.occurredOn = Instant.now();
    }

    @Override
    public String getEventId() {
        return eventId;
    }

    @Override
    public Instant getOccurredOn() {
        return occurredOn;
    }

    public LoanId getLoanId() {
        return loanId;
    }

    public CustomerId getCustomerId() {
        return customerId;
    }

    public BureauProvider getBureauProvider() {
        return bureauProvider;
    }

    public String getConsentReference() {
        return consentReference;
    }

    public int getScore() {
        return score;
    }

    public BureauRiskTier getRiskTier() {
        return riskTier;
    }
}
