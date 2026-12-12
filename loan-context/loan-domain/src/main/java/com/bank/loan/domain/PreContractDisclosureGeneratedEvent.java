package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event published when an LN-18 regulatory pre-contract credit disclosure is produced.
 */
public class PreContractDisclosureGeneratedEvent implements DomainEvent {

    private final String eventId;
    private final String disclosureId;
    private final CustomerId customerId;
    private final LoanCompliancePurpose purpose;
    private final Money principalAmount;
    private final BigDecimal effectiveAnnualApr;
    private final Money totalTaxAmount;
    private final Instant occurredOn;

    public PreContractDisclosureGeneratedEvent(
            String disclosureId,
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principalAmount,
            BigDecimal effectiveAnnualApr,
            Money totalTaxAmount) {
        this(
            disclosureId,
            customerId,
            purpose,
            principalAmount,
            effectiveAnnualApr,
            totalTaxAmount,
            Instant.now()
        );
    }

    public PreContractDisclosureGeneratedEvent(
            String disclosureId,
            CustomerId customerId,
            LoanCompliancePurpose purpose,
            Money principalAmount,
            BigDecimal effectiveAnnualApr,
            Money totalTaxAmount,
            Instant occurredOn) {
        if (disclosureId == null || disclosureId.isBlank()) {
            throw new IllegalArgumentException("Disclosure ID cannot be blank");
        }
        this.eventId = UUID.randomUUID().toString();
        this.disclosureId = disclosureId;
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.purpose = Objects.requireNonNull(purpose, "Purpose cannot be null");
        this.principalAmount = Objects.requireNonNull(principalAmount, "Principal cannot be null");
        this.effectiveAnnualApr = Objects.requireNonNull(effectiveAnnualApr, "Effective APR cannot be null");
        this.totalTaxAmount = Objects.requireNonNull(totalTaxAmount, "Total tax amount cannot be null");
        this.occurredOn = Objects.requireNonNull(occurredOn, "Occurred timestamp cannot be null");
    }

    @Override
    public String getEventId() {
        return eventId;
    }

    @Override
    public Instant getOccurredOn() {
        return occurredOn;
    }

    public String getDisclosureId() {
        return disclosureId;
    }

    public CustomerId getCustomerId() {
        return customerId;
    }

    public LoanCompliancePurpose getPurpose() {
        return purpose;
    }

    public Money getPrincipalAmount() {
        return principalAmount;
    }

    public BigDecimal getEffectiveAnnualApr() {
        return effectiveAnnualApr;
    }

    public Money getTotalTaxAmount() {
        return totalTaxAmount;
    }
}
