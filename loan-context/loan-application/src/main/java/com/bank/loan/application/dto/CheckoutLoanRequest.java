package com.bank.loan.application.dto;

import java.math.BigDecimal;

/**
 * LN-07: Application command DTO for originating a shopping loan at merchant checkout (up to 36 months).
 */
public record CheckoutLoanRequest(
    String customerId,
    BigDecimal principalAmount,
    String currency,
    BigDecimal annualInterestRate,
    Integer termInMonths,
    String merchantId,
    String orderId,
    String lenderId
) {
}
