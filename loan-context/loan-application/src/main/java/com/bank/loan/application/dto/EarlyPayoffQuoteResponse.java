package com.bank.loan.application.dto;

import com.bank.loan.domain.EarlyPayoffQuote;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Application DTO representing a calculated early payoff settlement quote.
 */
public record EarlyPayoffQuoteResponse(
    String loanId,
    LocalDate quoteDate,
    LocalDate validUntil,
    BigDecimal outstandingPrincipal,
    BigDecimal accruedInterest,
    BigDecimal earlySettlementFee,
    BigDecimal totalPayoffAmount,
    BigDecimal projectedInterestSavings,
    String currency
) {
    public static EarlyPayoffQuoteResponse from(EarlyPayoffQuote quote) {
        return new EarlyPayoffQuoteResponse(
            quote.loanId().getValue(),
            quote.quoteDate(),
            quote.validUntil(),
            quote.outstandingPrincipal().getAmount(),
            quote.accruedInterest().getAmount(),
            quote.earlySettlementFee().getAmount(),
            quote.totalPayoffAmount().getAmount(),
            quote.projectedInterestSavings().getAmount(),
            quote.totalPayoffAmount().getCurrency().getCurrencyCode()
        );
    }
}
