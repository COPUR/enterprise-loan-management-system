package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event published when a LN-11 pre-approved loan offer is generated.
 */
public class PreApprovedOfferGeneratedEvent implements DomainEvent {

    private final String eventId;
    private final String offerId;
    private final CustomerId customerId;
    private final Money preApprovedLimit;
    private final LocalDate expiresOn;
    private final boolean hardBureauImpact;
    private final Instant occurredOn;

    public PreApprovedOfferGeneratedEvent(
            String offerId,
            CustomerId customerId,
            Money preApprovedLimit,
            LocalDate expiresOn,
            boolean hardBureauImpact) {
        if (offerId == null || offerId.isBlank()) {
            throw new IllegalArgumentException("Offer ID cannot be blank");
        }
        this.eventId = UUID.randomUUID().toString();
        this.offerId = offerId;
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.preApprovedLimit = Objects.requireNonNull(preApprovedLimit, "Pre-approved limit cannot be null");
        this.expiresOn = Objects.requireNonNull(expiresOn, "Expiration date cannot be null");
        this.hardBureauImpact = hardBureauImpact;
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

    public String getOfferId() {
        return offerId;
    }

    public CustomerId getCustomerId() {
        return customerId;
    }

    public Money getPreApprovedLimit() {
        return preApprovedLimit;
    }

    public LocalDate getExpiresOn() {
        return expiresOn;
    }

    public boolean isHardBureauImpact() {
        return hardBureauImpact;
    }
}
