package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event emitted when a loan is settled in full ahead of schedule via early payoff.
 */
public class LoanEarlyPayoffExecutedEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final LocalDate settlementDate;
    private final Money totalPayoffAmount;
    private final Money projectedInterestSavings;
    private final Instant occurredOn;

    public LoanEarlyPayoffExecutedEvent(
            LoanId loanId,
            CustomerId customerId,
            LocalDate settlementDate,
            Money totalPayoffAmount,
            Money projectedInterestSavings) {
        this.eventId = UUID.randomUUID().toString();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.settlementDate = Objects.requireNonNull(settlementDate, "Settlement date cannot be null");
        this.totalPayoffAmount = Objects.requireNonNull(totalPayoffAmount, "Total payoff amount cannot be null");
        this.projectedInterestSavings = Objects.requireNonNull(projectedInterestSavings, "Projected savings cannot be null");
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

    public LocalDate getSettlementDate() {
        return settlementDate;
    }

    public Money getTotalPayoffAmount() {
        return totalPayoffAmount;
    }

    public Money getProjectedInterestSavings() {
        return projectedInterestSavings;
    }
}
