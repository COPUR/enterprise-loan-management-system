package com.bank.loan.domain;

import com.bank.loan.domain.service.LoanEligibilityService;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LN-11 Pre-Approved Limit and Offer Engine")
class PreApprovedOfferTest {

    private final LoanEligibilityService eligibilityService = new LoanEligibilityService();

    @Test
    @DisplayName("should generate 15-day pre-approved offer respecting 40% DTI, 500k cap, soft check, and domain event")
    void shouldGeneratePreApprovedOfferWithDtiAndCapCompliance() {
        Customer customer = stubCustomer(
            "CUST-OFFER-001",
            true,
            780,
            LocalDate.of(1992, 5, 14),
            new BigDecimal("20000"),
            new BigDecimal("1500")
        );
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);

        PreApprovedOffer offer = eligibilityService.generatePreApprovedOffer(customer, issuedOn);

        assertThat(offer.offerId()).startsWith("OFFER-");
        assertThat(offer.getId()).isEqualTo(offer.offerId());
        assertThat(offer.customerId()).isEqualTo(CustomerId.of("CUST-OFFER-001"));
        assertThat(offer.preApprovedLimit().getAmount()).isBetween(new BigDecimal("340000"), PreApprovedOffer.MAX_PRE_APPROVED_LIMIT);
        assertThat(offer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("5.25");
        assertThat(offer.recommendedTerm().getMonths()).isEqualTo(60);

        Money expectedPmt = LoanPaymentCalculator.calculateMonthlyPayment(
            offer.preApprovedLimit(),
            offer.offeredInterestRate(),
            offer.recommendedTerm()
        );
        assertThat(offer.estimatedMonthlyPayment()).isEqualTo(expectedPmt);
        BigDecimal totalDti = new BigDecimal("1500")
            .add(offer.estimatedMonthlyPayment().getAmount())
            .divide(new BigDecimal("20000"), 4, RoundingMode.HALF_UP);
        assertThat(totalDti).isLessThanOrEqualTo(new BigDecimal("0.4000"));

        assertThat(offer.creditScore()).isEqualTo(780);
        assertThat(offer.hardBureauPullRequired()).isFalse();
        assertThat(offer.creditCheckType()).isEqualTo("SOFT_PREQUALIFICATION");
        assertThat(offer.issuedDate()).isEqualTo(issuedOn);
        assertThat(offer.expiresOn()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(offer.status()).isEqualTo(PreApprovedOfferStatus.PRE_APPROVED);
        assertThat(offer.acceptedAmount()).isNull();
        assertThat(offer.acceptedTerm()).isNull();
        assertThat(offer.isExpiredAsOf(LocalDate.of(2026, 12, 27))).isFalse();
        assertThat(offer.isExpiredAsOf(LocalDate.of(2026, 12, 28))).isTrue();
        assertThat(offer.remainingValidityDays(LocalDate.of(2026, 12, 20))).isEqualTo(7L);

        assertThat(offer.getDomainEvents())
            .singleElement()
            .isInstanceOf(PreApprovedOfferGeneratedEvent.class)
            .satisfies(evt -> {
                PreApprovedOfferGeneratedEvent gen = (PreApprovedOfferGeneratedEvent) evt;
                assertThat(gen.getOfferId()).isEqualTo(offer.offerId());
                assertThat(gen.getCustomerId()).isEqualTo(offer.customerId());
                assertThat(gen.getPreApprovedLimit()).isEqualTo(offer.preApprovedLimit());
                assertThat(gen.getExpiresOn()).isEqualTo(offer.expiresOn());
                assertThat(gen.isHardBureauImpact()).isFalse();
            });
    }

    @Test
    @DisplayName("should differentiate offered APR and borrowing capacity by credit score tier and cap at 500k AED")
    void shouldDifferentiateOfferByCreditScoreTier() {
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreQualificationProfile prime = new PreQualificationProfile(
            CustomerId.of("CUST-PRIME-001"), true, 815, LocalDate.of(1990, 3, 1),
            new BigDecimal("10000"), new BigDecimal("1000")
        );
        PreQualificationProfile standard = new PreQualificationProfile(
            CustomerId.of("CUST-STD-001"), true, 660, LocalDate.of(1990, 3, 1),
            new BigDecimal("10000"), new BigDecimal("1000")
        );
        PreQualificationProfile highIncome = new PreQualificationProfile(
            CustomerId.of("CUST-CAP-001"), true, 830, LocalDate.of(1990, 3, 1),
            new BigDecimal("50000"), BigDecimal.ZERO
        );

        PreApprovedOffer primeOffer = eligibilityService.generatePreApprovedOffer(prime, issuedOn);
        PreApprovedOffer standardOffer = eligibilityService.generatePreApprovedOffer(standard, issuedOn);
        PreApprovedOffer cappedOffer = eligibilityService.generatePreApprovedOffer(highIncome, issuedOn);

        assertThat(primeOffer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("4.50");
        assertThat(standardOffer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("7.25");
        assertThat(primeOffer.preApprovedLimit().getAmount())
            .isGreaterThan(standardOffer.preApprovedLimit().getAmount());
        assertThat(cappedOffer.preApprovedLimit().getAmount()).isEqualByComparingTo(PreApprovedOffer.MAX_PRE_APPROVED_LIMIT);
    }

    @Test
    @DisplayName("should evaluate customer age against issuedOn date rather than system clock")
    void shouldEvaluateAgeUsingIssuedOnDate() {
        PreQualificationProfile turnsEighteenOnDec12 = new PreQualificationProfile(
            CustomerId.of("CUST-AGE-001"),
            true,
            760,
            LocalDate.of(2008, 12, 12),
            new BigDecimal("15000"),
            BigDecimal.ZERO
        );

        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(
            turnsEighteenOnDec12,
            LocalDate.of(2026, 12, 11)
        ))
            .isInstanceOf(PreQualificationRejectedException.class)
            .hasMessageContaining("not pre-qualified");

        PreApprovedOffer eligibleOffer = eligibilityService.generatePreApprovedOffer(
            turnsEighteenOnDec12,
            LocalDate.of(2026, 12, 12)
        );
        assertThat(eligibleOffer.status()).isEqualTo(PreApprovedOfferStatus.PRE_APPROVED);
    }

    @Test
    @DisplayName("should transition to ACCEPTED preserving identity/pre-limit, tracking accepted terms, and requiring hard bureau pull")
    void shouldAcceptOfferAndPreserveIdentity() {
        PreQualificationProfile profile = new PreQualificationProfile(
            CustomerId.of("CUST-ACCEPT-001"), true, 700, LocalDate.of(1991, 8, 20),
            new BigDecimal("18000"), new BigDecimal("1000")
        );
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreApprovedOffer activeOffer = eligibilityService.generatePreApprovedOffer(profile, issuedOn);

        PreApprovedOffer accepted = activeOffer.accept(
            Money.aed(new BigDecimal("100000")),
            LoanTerm.ofMonths(12),
            LocalDate.of(2026, 12, 20)
        );

        assertThat(accepted).isEqualTo(activeOffer);
        assertThat(accepted.status()).isEqualTo(PreApprovedOfferStatus.ACCEPTED);
        assertThat(accepted.hardBureauPullRequired()).isTrue();
        assertThat(accepted.creditCheckType()).isEqualTo("HARD_BUREAU_ON_ACCEPTANCE");
        assertThat(accepted.preApprovedLimit()).isEqualTo(activeOffer.preApprovedLimit());
        assertThat(accepted.recommendedTerm().getMonths()).isEqualTo(60);
        assertThat(accepted.acceptedAmount()).isEqualTo(Money.aed(new BigDecimal("100000")));
        assertThat(accepted.acceptedTerm()).isEqualTo(LoanTerm.ofMonths(12));
        assertThat(accepted.estimatedMonthlyPayment().getAmount()).isEqualByComparingTo("8606.64");
    }

    @Test
    @DisplayName("should reject expired, out-of-range term, currency mismatch, or over-limit acceptance and emit expiry event")
    void shouldRejectInvalidAcceptancesAndEmitExpiryEvent() {
        PreQualificationProfile profile = new PreQualificationProfile(
            CustomerId.of("CUST-EXPIRE-001"), true, 740, LocalDate.of(1991, 8, 20),
            new BigDecimal("18000"), new BigDecimal("1000")
        );
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreApprovedOffer activeOffer = eligibilityService.generatePreApprovedOffer(profile, issuedOn);

        assertThatThrownBy(() -> activeOffer.accept(
            Money.aed(new BigDecimal("50000")),
            LoanTerm.ofMonths(36),
            issuedOn.plusDays(16)
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("expired");

        assertThatThrownBy(() -> activeOffer.accept(
            Money.aed(new BigDecimal("50000")),
            LoanTerm.ofMonths(120),
            issuedOn.plusDays(5)
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("between 6 and 60");

        Money overLimit = activeOffer.preApprovedLimit().add(Money.aed(new BigDecimal("1")));
        assertThatThrownBy(() -> activeOffer.accept(
            overLimit,
            LoanTerm.ofMonths(36),
            issuedOn.plusDays(5)
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("pre-approved limit");

        assertThatThrownBy(() -> activeOffer.accept(
            Money.usd(new BigDecimal("50000")),
            LoanTerm.ofMonths(24),
            issuedOn.plusDays(1)
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("currency");

        assertThat(activeOffer.expireIfPastDue(issuedOn.plusDays(10)).status())
            .isEqualTo(PreApprovedOfferStatus.PRE_APPROVED);

        PreApprovedOffer expired = activeOffer.expireIfPastDue(issuedOn.plusDays(16));
        assertThat(expired.status()).isEqualTo(PreApprovedOfferStatus.EXPIRED);
        assertThat(expired.remainingValidityDays(issuedOn.plusDays(16))).isZero();
        assertThat(expired.getDomainEvents())
            .singleElement()
            .isInstanceOf(PreApprovedOfferExpiredEvent.class)
            .satisfies(evt -> {
                PreApprovedOfferExpiredEvent exp = (PreApprovedOfferExpiredEvent) evt;
                assertThat(exp.getOfferId()).isEqualTo(activeOffer.offerId());
                assertThat(exp.getExpiredOn()).isEqualTo(issuedOn.plusDays(16));
            });
    }

    @Test
    @DisplayName("should reject high DTI, excess active loans, and compute zero-rate PMT accurately")
    void shouldRejectHighDtiAndCalculateZeroRatePmt() {
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreQualificationProfile highDti = new PreQualificationProfile(
            CustomerId.of("CUST-DTI"), true, 780, LocalDate.of(1990, 1, 1),
            new BigDecimal("10000"), new BigDecimal("3950")
        );
        PreQualificationProfile tooManyLoans = new PreQualificationProfile(
            CustomerId.of("CUST-LOANS"), true, 780, LocalDate.of(1990, 1, 1),
            new BigDecimal("25000"), BigDecimal.ZERO, 3
        );

        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(highDti, issuedOn))
            .isInstanceOf(PreQualificationRejectedException.class)
            .hasMessageContaining("debt capacity");
        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(tooManyLoans, issuedOn))
            .isInstanceOf(PreQualificationRejectedException.class)
            .hasMessageContaining("maximum active loan");

        PreQualificationProfile highPaymentSingleLoan = new PreQualificationProfile(
            CustomerId.of("CUST-ONE-LOAN"), true, 780, LocalDate.of(1990, 1, 1),
            new BigDecimal("25000"), new BigDecimal("6000"), 1
        );
        PreApprovedOffer singleLoanOffer = eligibilityService.generatePreApprovedOffer(highPaymentSingleLoan, issuedOn);
        assertThat(singleLoanOffer.preApprovedLimit().getAmount()).isPositive();

        Money zeroRatePayment = PreApprovedOffer.calculateMonthlyPayment(
            Money.aed(new BigDecimal("12000")),
            InterestRate.zero(),
            LoanTerm.ofMonths(12)
        );
        assertThat(zeroRatePayment.getAmount()).isEqualByComparingTo("1000.00");
    }

    private static Customer stubCustomer(
            String customerId,
            boolean active,
            Integer creditScore,
            LocalDate dateOfBirth,
            BigDecimal monthlyIncome,
            BigDecimal obligations) {
        return new Customer() {
            @Override public CustomerId getId() { return CustomerId.of(customerId); }
            @Override public boolean isActive() { return active; }
            @Override public Integer getCreditScore() { return creditScore; }
            @Override public LocalDate getDateOfBirth() { return dateOfBirth; }
            @Override public BigDecimal getMonthlyIncome() { return monthlyIncome; }
            @Override public BigDecimal getExistingMonthlyObligations() { return obligations; }
            @Override public String getFirstName() { return "Synthetic"; }
            @Override public String getLastName() { return "Customer"; }
            @Override public String getEmail() { return "synthetic@example.com"; }
            @Override public String getPhoneNumber() { return "+971500000000"; }
        };
    }
}
