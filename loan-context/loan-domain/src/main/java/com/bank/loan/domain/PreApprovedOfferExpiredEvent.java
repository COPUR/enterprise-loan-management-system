package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event published when a LN-11 pre-approved loan offer expires after its 15-day window.
 */
public class PreApprovedOfferExpiredEvent implements DomainEvent {

    private final String eventId;
    private final String offerId;
    private final CustomerId customerId;
    private final LocalDate expiredOn;
    private final Instant occurredOn;

    public PreApprovedOfferExpiredEvent(String offerId, CustomerId customerId, LocalDate expiredOn) {
        if (offerId == null || offerId.isBlank()) {
            throw new IllegalArgumentException("Offer ID cannot be blank");
        }
        this.eventId = UUID.randomUUID().toString();
        this.offerId = offerId;
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.expiredOn = Objects.requireNonNull(expiredOn, "Expired date cannot be null");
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

    public LocalDate getExpiredOn() {
        return expiredOn;
    }
}
