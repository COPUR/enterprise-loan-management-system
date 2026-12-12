package com.bank.loan.application.dto;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO for LN-11 pre-approved loan limit and offer evaluation.
 */
public record GeneratePreApprovedOfferRequest(
    @NotBlank(message = "Customer ID is required")
    @Size(min = 3, max = 64, message = "Customer ID must be between 3 and 64 characters")
    @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "Customer ID contains unsupported characters")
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
    @Digits(integer = 10, fraction = 2, message = "Monthly income exceeds numeric precision bounds")
    BigDecimal monthlyIncome,

    @NotNull(message = "Existing monthly obligations are required")
    @PositiveOrZero(message = "Existing monthly obligations cannot be negative")
    @Digits(integer = 10, fraction = 2, message = "Existing monthly obligations exceed numeric precision bounds")
    BigDecimal existingMonthlyObligations
) {
}
