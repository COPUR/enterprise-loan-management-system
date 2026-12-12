package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable Value Object representing a LN-11 pre-approved loan limit and offer.
 *
 * Pre-qualification uses soft assessment only (no hard bureau impact until the
 * customer accepts the offer) and automatically expires after 15 days.
 */
public record PreApprovedOffer(
    String offerId,
    CustomerId customerId,
    Money preApprovedLimit,
    InterestRate offeredInterestRate,
    LoanTerm recommendedTerm,
    Money estimatedMonthlyPayment,
    int creditScore,
    boolean hardBureauPullRequired,
    String creditCheckType,
    LocalDate issuedDate,
    LocalDate expiresOn,
    PreApprovedOfferStatus status
) {
    public static final int PRE_APPROVAL_VALIDITY_DAYS = 15;
    public static final String SOFT_PREQUALIFICATION_CHECK = "SOFT_PREQUALIFICATION";
    public static final String HARD_BUREAU_ON_ACCEPTANCE_CHECK = "HARD_BUREAU_ON_ACCEPTANCE";

    public PreApprovedOffer {
        if (offerId == null || offerId.isBlank()) {
            throw new IllegalArgumentException("Offer ID cannot be blank");
        }
        Objects.requireNonNull(customerId, "Customer ID cannot be null");
        Objects.requireNonNull(preApprovedLimit, "Pre-approved limit cannot be null");
        if (!preApprovedLimit.isPositive()) {
            throw new IllegalArgumentException("Pre-approved limit must be positive");
        }
        Objects.requireNonNull(offeredInterestRate, "Offered interest rate cannot be null");
        Objects.requireNonNull(recommendedTerm, "Recommended term cannot be null");
        Objects.requireNonNull(estimatedMonthlyPayment, "Estimated monthly payment cannot be null");
        if (creditScore < 300 || creditScore > 850) {
            throw new IllegalArgumentException("Credit score must be between 300 and 850");
        }
        if (creditCheckType == null || creditCheckType.isBlank()) {
            throw new IllegalArgumentException("Credit check type cannot be blank");
        }
        Objects.requireNonNull(issuedDate, "Issued date cannot be null");
        Objects.requireNonNull(expiresOn, "Expiration date cannot be null");
        if (expiresOn.isBefore(issuedDate)) {
            throw new IllegalArgumentException("Expiration date cannot precede issued date");
        }
        Objects.requireNonNull(status, "Offer status cannot be null");
    }

    public static PreApprovedOffer issue(
            CustomerId customerId,
            Money preApprovedLimit,
            InterestRate offeredInterestRate,
            LoanTerm recommendedTerm,
            int creditScore,
            LocalDate issuedDate) {
        Objects.requireNonNull(issuedDate, "Issued date cannot be null");
        LocalDate expiresOn = issuedDate.plusDays(PRE_APPROVAL_VALIDITY_DAYS);
        Money monthlyPayment = calculateMonthlyPayment(preApprovedLimit, offeredInterestRate, recommendedTerm);
        return new PreApprovedOffer(
            "OFFER-" + UUID.randomUUID(),
            customerId,
            preApprovedLimit,
            offeredInterestRate,
            recommendedTerm,
            monthlyPayment,
            creditScore,
            false,
            SOFT_PREQUALIFICATION_CHECK,
            issuedDate,
            expiresOn,
            PreApprovedOfferStatus.PRE_APPROVED
        );
    }

    public static Money calculateMonthlyPayment(Money principal, InterestRate annualRate, LoanTerm term) {
        Objects.requireNonNull(principal, "Principal cannot be null");
        Objects.requireNonNull(annualRate, "Annual rate cannot be null");
        Objects.requireNonNull(term, "Term cannot be null");

        int months = term.getMonths();
        if (annualRate.isZero()) {
            BigDecimal equalInstallment = principal.getAmount()
                .divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
            return Money.of(equalInstallment, principal.getCurrency());
        }

        BigDecimal monthlyRate = annualRate.getMonthlyRate();
        BigDecimal factor = BigDecimal.ONE.add(monthlyRate).pow(months);
        BigDecimal numerator = principal.getAmount().multiply(monthlyRate).multiply(factor);
        BigDecimal denominator = factor.subtract(BigDecimal.ONE);
        BigDecimal installment = numerator.divide(denominator, 2, RoundingMode.HALF_UP);
        return Money.of(installment, principal.getCurrency());
    }

    public boolean isExpiredAsOf(LocalDate asOfDate) {
        Objects.requireNonNull(asOfDate, "As-of date cannot be null");
        return asOfDate.isAfter(expiresOn);
    }

    public long remainingValidityDays(LocalDate asOfDate) {
        Objects.requireNonNull(asOfDate, "As-of date cannot be null");
        if (status != PreApprovedOfferStatus.PRE_APPROVED || isExpiredAsOf(asOfDate)) {
            return 0L;
        }
        return Math.max(0L, ChronoUnit.DAYS.between(asOfDate, expiresOn));
    }

    public PreApprovedOffer accept(Money requestedAmount, LoanTerm requestedTerm, LocalDate acceptanceDate) {
        Objects.requireNonNull(requestedAmount, "Requested amount cannot be null");
        Objects.requireNonNull(requestedTerm, "Requested term cannot be null");
        Objects.requireNonNull(acceptanceDate, "Acceptance date cannot be null");

        if (status != PreApprovedOfferStatus.PRE_APPROVED) {
            throw new IllegalStateException("Only active pre-approved offers can be accepted; current status: " + status);
        }
        if (isExpiredAsOf(acceptanceDate)) {
            throw new IllegalStateException("Pre-approved offer has expired on " + expiresOn);
        }
        if (acceptanceDate.isBefore(issuedDate)) {
            throw new IllegalArgumentException("Acceptance date cannot precede issued date");
        }
        if (!requestedAmount.getCurrency().equals(preApprovedLimit.getCurrency())) {
            throw new IllegalArgumentException("Requested amount currency must match offer currency");
        }
        if (!requestedAmount.isPositive()) {
            throw new IllegalArgumentException("Requested amount must be positive");
        }
        if (requestedAmount.compareTo(preApprovedLimit) > 0) {
            throw new IllegalArgumentException("Requested amount exceeds pre-approved limit of " + preApprovedLimit);
        }

        Money recalculatedPayment = calculateMonthlyPayment(requestedAmount, offeredInterestRate, requestedTerm);
        return new PreApprovedOffer(
            offerId,
            customerId,
            preApprovedLimit,
            offeredInterestRate,
            requestedTerm,
            recalculatedPayment,
            creditScore,
            true,
            HARD_BUREAU_ON_ACCEPTANCE_CHECK,
            issuedDate,
            expiresOn,
            PreApprovedOfferStatus.ACCEPTED
        );
    }

    public PreApprovedOffer expireIfPastDue(LocalDate asOfDate) {
        Objects.requireNonNull(asOfDate, "As-of date cannot be null");
        if (status == PreApprovedOfferStatus.PRE_APPROVED && isExpiredAsOf(asOfDate)) {
            return new PreApprovedOffer(
                offerId,
                customerId,
                preApprovedLimit,
                offeredInterestRate,
                recommendedTerm,
                estimatedMonthlyPayment,
                creditScore,
                hardBureauPullRequired,
                creditCheckType,
                issuedDate,
                expiresOn,
                PreApprovedOfferStatus.EXPIRED
            );
        }
        return this;
    }
}
