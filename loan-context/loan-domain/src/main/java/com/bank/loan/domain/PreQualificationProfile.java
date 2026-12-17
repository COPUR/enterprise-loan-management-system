package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Narrow eligibility profile value object isolating pre-qualification data from contact PII.
 */
public record PreQualificationProfile(
    CustomerId customerId,
    boolean active,
    Integer creditScore,
    LocalDate dateOfBirth,
    BigDecimal monthlyIncome,
    BigDecimal existingMonthlyObligations,
    int activeLoansCount
) {
    public PreQualificationProfile {
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(dateOfBirth, "Date of birth cannot be null");
        Objects.requireNonNull(monthlyIncome, "Monthly income cannot be null");
        Objects.requireNonNull(existingMonthlyObligations, "Existing monthly obligations cannot be null");
        if (activeLoansCount < 0) {
            throw new IllegalArgumentException("Active loans count cannot be negative");
        }
    }

    public PreQualificationProfile(
            CustomerId customerId,
            boolean active,
            Integer creditScore,
            LocalDate dateOfBirth,
            BigDecimal monthlyIncome,
            BigDecimal existingMonthlyObligations) {
        this(customerId, active, creditScore, dateOfBirth, monthlyIncome, existingMonthlyObligations, 0);
    }

    public static PreQualificationProfile fromCustomer(Customer customer) {
        Objects.requireNonNull(customer, "Customer cannot be null");
        return new PreQualificationProfile(
            customer.getId(),
            customer.isActive(),
            customer.getCreditScore(),
            customer.getDateOfBirth(),
            customer.getMonthlyIncome(),
            customer.getExistingMonthlyObligations()
        );
    }
}
