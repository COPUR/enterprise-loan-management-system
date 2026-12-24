package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain event emitted when a collections/dunning action is recorded on an overdue loan (LN-13).
 */
public class LoanDunningRecordedEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final LocalDate assessmentDate;
    private final DunningAction action;
    private final long daysPastDue;
    private final Money overdueAmount;
    private final LoanStatus resultingStatus;
    private final String notes;
    private final Instant occurredOn;

    public LoanDunningRecordedEvent(
            LoanId loanId,
            CustomerId customerId,
            LocalDate assessmentDate,
            DunningAction action,
            long daysPastDue,
            Money overdueAmount,
            LoanStatus resultingStatus,
            String notes) {
        this.eventId = UUID.randomUUID().toString();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.assessmentDate = Objects.requireNonNull(assessmentDate, "Assessment date cannot be null");
        this.action = Objects.requireNonNull(action, "Dunning action cannot be null");
        this.daysPastDue = daysPastDue;
        this.overdueAmount = Objects.requireNonNull(overdueAmount, "Overdue amount cannot be null");
        this.resultingStatus = Objects.requireNonNull(resultingStatus, "Resulting status cannot be null");
        this.notes = Objects.requireNonNull(notes, "Dunning notes cannot be null");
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

    public LocalDate getAssessmentDate() {
        return assessmentDate;
    }

    public DunningAction getAction() {
        return action;
    }

    public long getDaysPastDue() {
        return daysPastDue;
    }

    public Money getOverdueAmount() {
        return overdueAmount;
    }

    public LoanStatus getResultingStatus() {
        return resultingStatus;
    }

    public String getNotes() {
        return notes;
    }
}
