package com.bank.loan.application.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * LN-14: Application command DTO for human-approved loan restructuring/rescheduling.
 */
public record RestructureLoanRequest(
    Integer newTermInMonths,
    BigDecimal newAnnualInterestRate,
    LocalDate restructureDate,
    String reason,
    String approvedBy
) {
}
