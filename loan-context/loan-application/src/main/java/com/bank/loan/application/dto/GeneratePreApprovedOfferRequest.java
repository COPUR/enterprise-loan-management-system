package com.bank.loan.application.dto;

import com.bank.loan.domain.Customer;
import com.bank.shared.kernel.domain.CustomerId;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO for LN-11 pre-approved loan limit and offer evaluation.
 */
public record GeneratePreApprovedOfferRequest(
    @NotBlank(message = "Customer ID is required")
    String customerId,

    @NotNull(message = "Credit score is required")
    @Min(value = 300, message = "Credit score must be between 300 and 850")
    @Max(value = 850, message = "Credit score must be between 300 and 850")
    Integer creditScore,

    @NotNull(message = "Date of birth is required")
    @Past(message = "Date of birth must be in the past")
    LocalDate dateOfBirth,

    @NotNull(message = "Monthly income is required")
    @Positive(message = "Monthly income must be positive")
    BigDecimal monthlyIncome,

    @NotNull(message = "Existing monthly obligations are required")
    @PositiveOrZero(message = "Existing monthly obligations cannot be negative")
    BigDecimal existingMonthlyObligations,

    Boolean active,

    LocalDate asOfDate
) {
    public Customer toDomainCustomer() {
        CustomerId id = CustomerId.of(customerId.trim());
        boolean isCustomerActive = active == null || active;
        return new Customer() {
            @Override
            public CustomerId getId() {
                return id;
            }

            @Override
            public boolean isActive() {
                return isCustomerActive;
            }

            @Override
            public Integer getCreditScore() {
                return creditScore;
            }

            @Override
            public LocalDate getDateOfBirth() {
                return dateOfBirth;
            }

            @Override
            public BigDecimal getMonthlyIncome() {
                return monthlyIncome;
            }

            @Override
            public BigDecimal getExistingMonthlyObligations() {
                return existingMonthlyObligations;
            }

            @Override
            public String getFirstName() {
                return "";
            }

            @Override
            public String getLastName() {
                return "";
            }

            @Override
            public String getEmail() {
                return "";
            }

            @Override
            public String getPhoneNumber() {
                return "";
            }
        };
    }
}
