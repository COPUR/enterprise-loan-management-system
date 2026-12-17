package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * LN-07: Domain event emitted when a shopping loan is originated at merchant checkout.
 */
public final class ShoppingLoanCheckoutCreatedEvent implements DomainEvent {

    private final String eventId;
    private final LoanId loanId;
    private final CustomerId customerId;
    private final String merchantId;
    private final String orderId;
    private final String lenderId;
    private final Money principalAmount;
    private final int termInMonths;
    private final BigDecimal annualInterestRate;
    private final Instant occurredOn;

    public ShoppingLoanCheckoutCreatedEvent(
            LoanId loanId,
            CustomerId customerId,
            String merchantId,
            String orderId,
            String lenderId,
            Money principalAmount,
            int termInMonths,
            BigDecimal annualInterestRate) {
        this.eventId = UUID.randomUUID().toString();
        this.loanId = Objects.requireNonNull(loanId, "Loan ID cannot be null");
        this.customerId = Objects.requireNonNull(customerId, "Customer ID cannot be null");
        this.merchantId = Objects.requireNonNull(merchantId, "Merchant ID cannot be null");
        this.orderId = Objects.requireNonNull(orderId, "Order ID cannot be null");
        this.lenderId = Objects.requireNonNull(lenderId, "Lender ID cannot be null");
        this.principalAmount = Objects.requireNonNull(principalAmount, "Principal amount cannot be null");
        this.termInMonths = termInMonths;
        this.annualInterestRate = Objects.requireNonNull(annualInterestRate, "Annual interest rate cannot be null");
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

    public String getMerchantId() {
        return merchantId;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getLenderId() {
        return lenderId;
    }

    public Money getPrincipalAmount() {
        return principalAmount;
    }

    public int getTermInMonths() {
        return termInMonths;
    }

    public BigDecimal getAnnualInterestRate() {
        return annualInterestRate;
    }
}
