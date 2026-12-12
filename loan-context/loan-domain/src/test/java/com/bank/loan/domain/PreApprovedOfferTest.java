package com.bank.loan.domain;

import com.bank.loan.domain.service.LoanEligibilityService;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LN-11 Pre-Approved Limit and Offer Engine")
class PreApprovedOfferTest {

    private final LoanEligibilityService eligibilityService = new LoanEligibilityService();

    @Test
    @DisplayName("should generate 15-day pre-approved offer with no hard bureau impact until accepted")
    void shouldGeneratePreApprovedOfferWithNoBureauImpactAndFifteenDayExpiry() {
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
        assertThat(offer.customerId()).isEqualTo(CustomerId.of("CUST-OFFER-001"));
        assertThat(offer.preApprovedLimit()).isEqualTo(Money.aed(new BigDecimal("390000")));
        assertThat(offer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("5.25");
        assertThat(offer.recommendedTerm().getMonths()).isEqualTo(60);
        assertThat(offer.estimatedMonthlyPayment().getAmount()).isPositive();
        assertThat(offer.creditScore()).isEqualTo(780);
        assertThat(offer.hardBureauPullRequired()).isFalse();
        assertThat(offer.creditCheckType()).isEqualTo("SOFT_PREQUALIFICATION");
        assertThat(offer.issuedDate()).isEqualTo(issuedOn);
        assertThat(offer.expiresOn()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(offer.status()).isEqualTo(PreApprovedOfferStatus.PRE_APPROVED);
        assertThat(offer.isExpiredAsOf(LocalDate.of(2026, 12, 27))).isFalse();
        assertThat(offer.isExpiredAsOf(LocalDate.of(2026, 12, 28))).isTrue();
        assertThat(offer.remainingValidityDays(LocalDate.of(2026, 12, 20))).isEqualTo(7L);
    }

    @Test
    @DisplayName("should differentiate offered APR and limit by credit score tier")
    void shouldDifferentiateOfferByCreditScoreTier() {
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        Customer primeCustomer = stubCustomer(
            "CUST-PRIME-001", true, 815, LocalDate.of(1990, 3, 1),
            new BigDecimal("25000"), BigDecimal.ZERO
        );
        Customer standardCustomer = stubCustomer(
            "CUST-STD-001", true, 660, LocalDate.of(1990, 3, 1),
            new BigDecimal("25000"), BigDecimal.ZERO
        );

        PreApprovedOffer primeOffer = eligibilityService.generatePreApprovedOffer(primeCustomer, issuedOn);
        PreApprovedOffer standardOffer = eligibilityService.generatePreApprovedOffer(standardCustomer, issuedOn);

        assertThat(primeOffer.offeredInterestRate().getAnnualRate())
            .isLessThan(standardOffer.offeredInterestRate().getAnnualRate());
        assertThat(primeOffer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("4.50");
        assertThat(standardOffer.offeredInterestRate().getAnnualRate()).isEqualByComparingTo("7.25");
        assertThat(primeOffer.preApprovedLimit().getAmount())
            .isGreaterThanOrEqualTo(standardOffer.preApprovedLimit().getAmount());
    }

    @Test
    @DisplayName("should reject pre-approved offer generation when customer is not pre-qualified")
    void shouldRejectIneligibleCustomerOfferGeneration() {
        Customer ineligible = stubCustomer(
            "CUST-LOW-SCORE",
            true,
            560,
            LocalDate.of(1990, 1, 1),
            new BigDecimal("20000"),
            BigDecimal.ZERO
        );

        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(ineligible, LocalDate.of(2026, 12, 12)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("not pre-qualified");
    }

    @Test
    @DisplayName("should transition to ACCEPTED and require hard bureau check only upon acceptance")
    void shouldAcceptOfferAndRequireHardBureauCheckOnAcceptance() {
        Customer customer = stubCustomer(
            "CUST-ACCEPT-001",
            true,
            760,
            LocalDate.of(1991, 8, 20),
            new BigDecimal("18000"),
            new BigDecimal("1000")
        );
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreApprovedOffer activeOffer = eligibilityService.generatePreApprovedOffer(customer, issuedOn);

        PreApprovedOffer accepted = activeOffer.accept(
            Money.aed(new BigDecimal("100000")),
            LoanTerm.ofMonths(36),
            LocalDate.of(2026, 12, 20)
        );

        assertThat(accepted.status()).isEqualTo(PreApprovedOfferStatus.ACCEPTED);
        assertThat(accepted.hardBureauPullRequired()).isTrue();
        assertThat(accepted.creditCheckType()).isEqualTo("HARD_BUREAU_ON_ACCEPTANCE");
        assertThat(accepted.recommendedTerm().getMonths()).isEqualTo(36);
        assertThat(accepted.estimatedMonthlyPayment().getAmount()).isPositive();
    }

    @Test
    @DisplayName("should reject acceptance after 15-day expiry or when requested amount exceeds pre-limit")
    void shouldRejectExpiredOrOverLimitAcceptance() {
        Customer customer = stubCustomer(
            "CUST-EXPIRE-001",
            true,
            740,
            LocalDate.of(1991, 8, 20),
            new BigDecimal("18000"),
            new BigDecimal("1000")
        );
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        PreApprovedOffer activeOffer = eligibilityService.generatePreApprovedOffer(customer, issuedOn);

        assertThatThrownBy(() -> activeOffer.accept(
            Money.aed(new BigDecimal("50000")),
            LoanTerm.ofMonths(36),
            issuedOn.plusDays(16)
        ))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("expired");

        Money overLimit = activeOffer.preApprovedLimit().add(Money.aed(new BigDecimal("1")));
        assertThatThrownBy(() -> activeOffer.accept(
            overLimit,
            LoanTerm.ofMonths(36),
            issuedOn.plusDays(5)
        ))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("pre-approved limit");

        PreApprovedOffer expired = activeOffer.expireIfPastDue(issuedOn.plusDays(16));
        assertThat(expired.status()).isEqualTo(PreApprovedOfferStatus.EXPIRED);
        assertThat(expired.remainingValidityDays(issuedOn.plusDays(16))).isZero();
    }

    @Test
    @DisplayName("should expose offer lifecycle domain events")
    void shouldCreateOfferDomainEvents() {
        CustomerId customerId = CustomerId.of("CUST-EVT-001");
        PreApprovedOfferGeneratedEvent generated = new PreApprovedOfferGeneratedEvent(
            "OFFER-EVT-1",
            customerId,
            Money.aed(new BigDecimal("150000")),
            LocalDate.of(2026, 12, 27),
            false
        );
        PreApprovedOfferExpiredEvent expired = new PreApprovedOfferExpiredEvent(
            "OFFER-EVT-1",
            customerId,
            LocalDate.of(2026, 12, 28)
        );

        assertThat(generated.getEventId()).isNotBlank();
        assertThat(generated.getOccurredOn()).isNotNull();
        assertThat(generated.isHardBureauImpact()).isFalse();
        assertThat(generated.getExpiresOn()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(expired.getEventId()).isNotBlank();
        assertThat(expired.getOfferId()).isEqualTo("OFFER-EVT-1");
        assertThat(expired.getExpiredOn()).isEqualTo(LocalDate.of(2026, 12, 28));
    }

    @Test
    @DisplayName("should validate score tiers, debt capacity, active loan caps, and offer boundaries")
    void shouldCoverValidationAndTierBoundaries() {
        LocalDate issuedOn = LocalDate.of(2026, 12, 12);
        Customer tier700 = stubCustomer("CUST-700", true, 710, LocalDate.of(1990, 1, 1), new BigDecimal("20000"), BigDecimal.ZERO);
        Customer tier600 = stubCustomer("CUST-600", true, 620, LocalDate.of(1990, 1, 1), new BigDecimal("20000"), BigDecimal.ZERO);
        Customer highDti = stubCustomer("CUST-DTI", true, 780, LocalDate.of(1990, 1, 1), new BigDecimal("10000"), new BigDecimal("3950"));
        Customer tooManyLoans = stubCustomer("CUST-LOANS", true, 780, LocalDate.of(1990, 1, 1), new BigDecimal("25000"), new BigDecimal("6000"));

        assertThat(eligibilityService.generatePreApprovedOffer(tier700, issuedOn).offeredInterestRate().getAnnualRate())
            .isEqualByComparingTo("6.00");
        assertThat(eligibilityService.generatePreApprovedOffer(tier600, issuedOn).offeredInterestRate().getAnnualRate())
            .isEqualByComparingTo("8.50");
        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(highDti, issuedOn))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("debt capacity");
        assertThatThrownBy(() -> eligibilityService.generatePreApprovedOffer(tooManyLoans, issuedOn))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("maximum active loan");

        PreApprovedOffer offer = eligibilityService.generatePreApprovedOffer(tier700);
        assertThat(offer.expireIfPastDue(offer.issuedDate().plusDays(10)).status())
            .isEqualTo(PreApprovedOfferStatus.PRE_APPROVED);
        PreApprovedOffer accepted = offer.accept(
            Money.aed(new BigDecimal("50000")),
            LoanTerm.ofMonths(24),
            offer.issuedDate().plusDays(1)
        );
        assertThatThrownBy(() -> accepted.accept(Money.aed(new BigDecimal("10000")), LoanTerm.ofMonths(12), offer.issuedDate().plusDays(2)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("ACCEPTED");
        assertThatThrownBy(() -> offer.accept(Money.usd(new BigDecimal("50000")), LoanTerm.ofMonths(24), offer.issuedDate().plusDays(1)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("currency");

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
            @Override
            public CustomerId getId() {
                return CustomerId.of(customerId);
            }

            @Override
            public boolean isActive() {
                return active;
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
                return obligations;
            }

            @Override
            public String getFirstName() {
                return "Amina";
            }

            @Override
            public String getLastName() {
                return "Al-Mansoori";
            }

            @Override
            public String getEmail() {
                return "amina@example.com";
            }

            @Override
            public String getPhoneNumber() {
                return "+971500000000";
            }
        };
    }
}
