package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;

/**
 * Domain event emitted when a disbursed/active loan is restructured with revised rate or term.
 */
public class LoanRestructuredEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final InterestRate newInterestRate;
    private final int newTermMonths;
    private final Money outstandingBalance;
    private final String reason;
    private final Instant occurredOn;

    public LoanRestructuredEvent(
            LoanId loanId,
            CustomerId customerId,
            InterestRate newInterestRate,
            int newTermMonths,
            Money outstandingBalance,
            String reason) {
        this.eventId = java.util.UUID.randomUUID().toString();
        this.loanId = loanId;
        this.customerId = customerId;
        this.newInterestRate = newInterestRate;
        this.newTermMonths = newTermMonths;
        this.outstandingBalance = outstandingBalance;
        this.reason = reason;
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

    public InterestRate getNewInterestRate() {
        return newInterestRate;
    }

    public int getNewTermMonths() {
        return newTermMonths;
    }

    public Money getOutstandingBalance() {
        return outstandingBalance;
    }

    public String getReason() {
        return reason;
    }
}
