package com.bank.loan.application.dto;

import com.bank.loan.domain.LoanCompliancePurpose;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO for LN-18 consumer-credit BSMV/KKDF/APR pre-contract disclosure calculation.
 */
public record GeneratePreContractDisclosureRequest(
    @NotBlank(message = "Customer ID is required")
    @Size(min = 3, max = 64, message = "Customer ID must be between 3 and 64 characters")
    @Pattern(regexp = "^[A-Za-z0-9._-]+$", message = "Customer ID contains unsupported characters")
    String customerId,

    @NotNull(message = "Loan compliance purpose is required")
    LoanCompliancePurpose purpose,

    @NotNull(message = "Principal amount is required")
    @Positive(message = "Principal amount must be positive")
    @Digits(integer = 10, fraction = 2, message = "Principal amount exceeds numeric precision bounds")
    BigDecimal principalAmount,

    @NotBlank(message = "Currency code is required")
    @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a 3-letter ISO-4217 code")
    String currency,

    @NotNull(message = "Nominal annual interest rate is required")
    @PositiveOrZero(message = "Nominal annual interest rate cannot be negative")
    @DecimalMax(value = "100.00", message = "Nominal annual interest rate cannot exceed 100%")
    @Digits(integer = 3, fraction = 4, message = "Nominal annual interest rate exceeds precision bounds")
    BigDecimal nominalAnnualInterestRate,

    @NotNull(message = "Term in months is required")
    @Min(value = 1, message = "Term in months must be at least 1 month")
    @Max(value = 360, message = "Term in months cannot exceed 360 months")
    Integer termInMonths,

    @NotNull(message = "Allocation fee is required")
    @PositiveOrZero(message = "Allocation fee cannot be negative")
    @Digits(integer = 10, fraction = 2, message = "Allocation fee exceeds numeric precision bounds")
    BigDecimal allocationFee,

    LocalDate contractDate
) {
    public GeneratePreContractDisclosureRequest(
            String customerId,
            LoanCompliancePurpose purpose,
            BigDecimal principalAmount,
            String currency,
            BigDecimal nominalAnnualInterestRate,
            Integer termInMonths,
            BigDecimal allocationFee) {
        this(
            customerId,
            purpose,
            principalAmount,
            currency,
            nominalAnnualInterestRate,
            termInMonths,
            allocationFee,
            null
        );
    }
}
