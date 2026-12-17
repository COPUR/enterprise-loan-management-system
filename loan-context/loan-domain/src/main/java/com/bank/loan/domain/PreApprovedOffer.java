package com.bank.loan.domain;

import com.bank.shared.kernel.domain.AggregateRoot;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Domain Entity / Aggregate Root representing a LN-11 pre-approved loan limit and offer.
 *
 * Pre-qualification uses soft assessment only (no hard bureau impact until the
 * customer accepts the offer) and automatically expires after 15 days.
 */
public final class PreApprovedOffer extends AggregateRoot<String> {

    public static final int PRE_APPROVAL_VALIDITY_DAYS = 15;
    public static final BigDecimal MAX_PRE_APPROVED_LIMIT = new BigDecimal("500000.00");
    public static final int MIN_OFFER_TERM_MONTHS = 6;
    public static final int MAX_OFFER_TERM_MONTHS = 60;
    public static final String SOFT_PREQUALIFICATION_CHECK = "SOFT_PREQUALIFICATION";
    public static final String HARD_BUREAU_ON_ACCEPTANCE_CHECK = "HARD_BUREAU_ON_ACCEPTANCE";

    private final String offerId;
    private final CustomerId customerId;
    private final Money preApprovedLimit;
    private final InterestRate offeredInterestRate;
    private final LoanTerm recommendedTerm;
    private final Money estimatedMonthlyPayment;
    private final int creditScore;
    private final boolean hardBureauPullRequired;
    private final String creditCheckType;
    private final LocalDate issuedDate;
    private final LocalDate expiresOn;
    private final PreApprovedOfferStatus status;
    private final Money acceptedAmount;
    private final LoanTerm acceptedTerm;

    private PreApprovedOffer(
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
            PreApprovedOfferStatus status,
            Money acceptedAmount,
            LoanTerm acceptedTerm) {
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
        if (!estimatedMonthlyPayment.getCurrency().equals(preApprovedLimit.getCurrency())) {
            throw new IllegalArgumentException("Estimated payment currency must match pre-approved limit currency");
        }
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
        validateStateInvariants(status, hardBureauPullRequired, creditCheckType, acceptedAmount, acceptedTerm, preApprovedLimit);

        this.offerId = offerId;
        this.customerId = customerId;
        this.preApprovedLimit = preApprovedLimit;
        this.offeredInterestRate = offeredInterestRate;
        this.recommendedTerm = recommendedTerm;
        this.estimatedMonthlyPayment = estimatedMonthlyPayment;
        this.creditScore = creditScore;
        this.hardBureauPullRequired = hardBureauPullRequired;
        this.creditCheckType = creditCheckType;
        this.issuedDate = issuedDate;
        this.expiresOn = expiresOn;
        this.status = status;
        this.acceptedAmount = acceptedAmount;
        this.acceptedTerm = acceptedTerm;
    }

    private static void validateStateInvariants(
            PreApprovedOfferStatus status,
            boolean hardBureauPullRequired,
            String creditCheckType,
            Money acceptedAmount,
            LoanTerm acceptedTerm,
            Money preApprovedLimit) {
        if (status == PreApprovedOfferStatus.ACCEPTED) {
            if (!hardBureauPullRequired || !HARD_BUREAU_ON_ACCEPTANCE_CHECK.equals(creditCheckType)) {
                throw new IllegalArgumentException("Accepted offer must require hard bureau check");
            }
            Objects.requireNonNull(acceptedAmount, "Accepted amount cannot be null when offer is accepted");
            Objects.requireNonNull(acceptedTerm, "Accepted term cannot be null when offer is accepted");
            if (acceptedAmount.compareTo(preApprovedLimit) > 0) {
                throw new IllegalArgumentException("Accepted amount cannot exceed pre-approved limit");
            }
        } else {
            if (hardBureauPullRequired || !SOFT_PREQUALIFICATION_CHECK.equals(creditCheckType)) {
                throw new IllegalArgumentException("Non-accepted offer must stay soft pre-qualification only");
            }
            if (acceptedAmount != null || acceptedTerm != null) {
                throw new IllegalArgumentException("Non-accepted offer cannot carry accepted amount or term");
            }
        }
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
        Money monthlyPayment = LoanPaymentCalculator.calculateMonthlyPayment(
            preApprovedLimit,
            offeredInterestRate,
            recommendedTerm
        );
        PreApprovedOffer offer = new PreApprovedOffer(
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
            PreApprovedOfferStatus.PRE_APPROVED,
            null,
            null
        );
        offer.addDomainEvent(new PreApprovedOfferGeneratedEvent(
            offer.offerId,
            offer.customerId,
            offer.preApprovedLimit,
            offer.expiresOn,
            offer.hardBureauPullRequired
        ));
        return offer;
    }

    public static Money calculateMonthlyPayment(Money principal, InterestRate annualRate, LoanTerm term) {
        return LoanPaymentCalculator.calculateMonthlyPayment(principal, annualRate, term);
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
        if (requestedTerm.getMonths() < MIN_OFFER_TERM_MONTHS || requestedTerm.getMonths() > MAX_OFFER_TERM_MONTHS) {
            throw new IllegalArgumentException(
                "Requested term must be between " + MIN_OFFER_TERM_MONTHS + " and " + MAX_OFFER_TERM_MONTHS + " months"
            );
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

        Money recalculatedPayment = LoanPaymentCalculator.calculateMonthlyPayment(
            requestedAmount,
            offeredInterestRate,
            requestedTerm
        );
        return new PreApprovedOffer(
            offerId,
            customerId,
            preApprovedLimit,
            offeredInterestRate,
            recommendedTerm,
            recalculatedPayment,
            creditScore,
            true,
            HARD_BUREAU_ON_ACCEPTANCE_CHECK,
            issuedDate,
            expiresOn,
            PreApprovedOfferStatus.ACCEPTED,
            requestedAmount,
            requestedTerm
        );
    }

    public PreApprovedOffer expireIfPastDue(LocalDate asOfDate) {
        Objects.requireNonNull(asOfDate, "As-of date cannot be null");
        if (status == PreApprovedOfferStatus.PRE_APPROVED && isExpiredAsOf(asOfDate)) {
            PreApprovedOffer expired = new PreApprovedOffer(
                offerId,
                customerId,
                preApprovedLimit,
                offeredInterestRate,
                recommendedTerm,
                estimatedMonthlyPayment,
                creditScore,
                false,
                SOFT_PREQUALIFICATION_CHECK,
                issuedDate,
                expiresOn,
                PreApprovedOfferStatus.EXPIRED,
                null,
                null
            );
            expired.addDomainEvent(new PreApprovedOfferExpiredEvent(offerId, customerId, asOfDate));
            return expired;
        }
        return this;
    }

    @Override
    public String getId() {
        return offerId;
    }

    public String offerId() {
        return offerId;
    }

    public CustomerId customerId() {
        return customerId;
    }

    public Money preApprovedLimit() {
        return preApprovedLimit;
    }

    public InterestRate offeredInterestRate() {
        return offeredInterestRate;
    }

    public LoanTerm recommendedTerm() {
        return recommendedTerm;
    }

    public Money estimatedMonthlyPayment() {
        return estimatedMonthlyPayment;
    }

    public int creditScore() {
        return creditScore;
    }

    public boolean hardBureauPullRequired() {
        return hardBureauPullRequired;
    }

    public String creditCheckType() {
        return creditCheckType;
    }

    public LocalDate issuedDate() {
        return issuedDate;
    }

    public LocalDate expiresOn() {
        return expiresOn;
    }

    public PreApprovedOfferStatus status() {
        return status;
    }

    public Money acceptedAmount() {
        return acceptedAmount;
    }

    public LoanTerm acceptedTerm() {
        return acceptedTerm;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PreApprovedOffer other)) {
            return false;
        }
        return Objects.equals(offerId, other.offerId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(offerId);
    }
}
