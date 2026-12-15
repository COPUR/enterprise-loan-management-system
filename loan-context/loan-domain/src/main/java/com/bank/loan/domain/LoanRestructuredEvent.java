package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * LN-14: Domain event emitted when an active loan is restructured with human approval.
 */
public final class LoanRestructuredEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final LoanTerm previousTerm;
    private final LoanTerm newTerm;
    private final InterestRate previousRate;
    private final InterestRate newRate;
    private final Money restructuredPrincipal;
    private final LocalDate restructureDate;
    private final String reason;
    private final String approvedBy;
    private final Instant occurredOn;

    public LoanRestructuredEvent(
            LoanId loanId,
            CustomerId customerId,
            LoanTerm previousTerm,
            LoanTerm newTerm,
            InterestRate previousRate,
            InterestRate newRate,
            Money restructuredPrincipal,
            LocalDate restructureDate,
            String reason,
            String approvedBy) {
        this.eventId = UUID.randomUUID().toString();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.previousTerm = Objects.requireNonNull(previousTerm, "Previous term cannot be null");
        this.newTerm = Objects.requireNonNull(newTerm, "New term cannot be null");
        this.previousRate = Objects.requireNonNull(previousRate, "Previous rate cannot be null");
        this.newRate = Objects.requireNonNull(newRate, "New rate cannot be null");
        this.restructuredPrincipal = Objects.requireNonNull(restructuredPrincipal, "Restructured principal cannot be null");
        this.restructureDate = Objects.requireNonNull(restructureDate, "Restructure date cannot be null");
        this.reason = Objects.requireNonNull(reason, "Reason cannot be null");
        this.approvedBy = Objects.requireNonNull(approvedBy, "Approver cannot be null");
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

    public LoanTerm getPreviousTerm() {
        return previousTerm;
    }

    public LoanTerm getNewTerm() {
        return newTerm;
    }

    public InterestRate getPreviousRate() {
        return previousRate;
    }

    public InterestRate getNewRate() {
        return newRate;
    }

    public Money getRestructuredPrincipal() {
        return restructuredPrincipal;
    }

    public LocalDate getRestructureDate() {
        return restructureDate;
    }

    public String getReason() {
        return reason;
    }

    public String getApprovedBy() {
        return approvedBy;
    }
}
