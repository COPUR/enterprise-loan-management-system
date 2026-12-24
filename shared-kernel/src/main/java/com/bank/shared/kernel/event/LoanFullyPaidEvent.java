package com.bank.shared.kernel.event;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;

/**
 * Shared event contract for loan fully paid
 */
public class LoanFullyPaidEvent implements DomainEvent {
    
    private final String eventId;
    private final String loanId;
    private final CustomerId customerId;
    private final Money releasedAmount;
    private final Instant occurredOn;
    
    public LoanFullyPaidEvent(String loanId, CustomerId customerId) {
        this(loanId, customerId, null);
    }

    public LoanFullyPaidEvent(String loanId, CustomerId customerId, Money releasedAmount) {
        this.eventId = java.util.UUID.randomUUID().toString();
        this.loanId = loanId;
        this.customerId = customerId;
        this.releasedAmount = releasedAmount;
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
    
    public String getLoanId() {
        return loanId;
    }
    
    public CustomerId getCustomerId() {
        return customerId;
    }

    public Money getReleasedAmount() {
        return releasedAmount;
    }
}