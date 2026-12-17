package com.bank.loan.application.dto;

import com.bank.loan.domain.PreApprovedOffer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Response DTO representing a LN-11 pre-approved loan limit and offer.
 */
public record PreApprovedOfferResponse(
    String offerId,
    String customerId,
    BigDecimal preApprovedLimit,
    String currency,
    BigDecimal offeredAnnualInterestRate,
    Integer recommendedTermMonths,
    BigDecimal estimatedMonthlyPayment,
    Integer creditScore,
    Boolean hardBureauPullRequired,
    String creditCheckType,
    LocalDate issuedDate,
    LocalDate expiresOn,
    Long remainingValidityDays,
    String status,
    Instant assessedAt
) {
    public static PreApprovedOfferResponse from(PreApprovedOffer offer, LocalDate asOfDate, Instant assessedAt) {
        return new PreApprovedOfferResponse(
            offer.offerId(),
            offer.customerId().getValue(),
            offer.preApprovedLimit().getAmount(),
            offer.preApprovedLimit().getCurrency().getCurrencyCode(),
            offer.offeredInterestRate().getAnnualRate(),
            offer.recommendedTerm().getMonths(),
            offer.estimatedMonthlyPayment().getAmount(),
            offer.creditScore(),
            offer.hardBureauPullRequired(),
            offer.creditCheckType(),
            offer.issuedDate(),
            offer.expiresOn(),
            offer.remainingValidityDays(asOfDate),
            offer.status().name(),
            assessedAt
        );
    }
}
