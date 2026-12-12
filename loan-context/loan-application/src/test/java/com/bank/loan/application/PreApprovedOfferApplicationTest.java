package com.bank.loan.application;

import com.bank.loan.application.dto.GeneratePreApprovedOfferRequest;
import com.bank.loan.application.dto.PreApprovedOfferResponse;
import com.bank.loan.domain.LoanRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
@DisplayName("LN-11 Pre-Approved Offer Application Service Tests")
class PreApprovedOfferApplicationTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @InjectMocks
    private LoanManagementService loanService;

    @Test
    @DisplayName("should generate 15-day pre-approved offer response with soft credit check")
    void shouldGeneratePreApprovedOfferResponse() {
        LocalDate assessmentDate = LocalDate.of(2026, 12, 12);
        GeneratePreApprovedOfferRequest request = new GeneratePreApprovedOfferRequest(
            "CUST-APP-001",
            760,
            LocalDate.of(1990, 4, 15),
            new BigDecimal("22000"),
            new BigDecimal("1800"),
            true,
            assessmentDate
        );

        PreApprovedOfferResponse response = loanService.generatePreApprovedOffer(request);

        assertThat(response.offerId()).startsWith("OFFER-");
        assertThat(response.customerId()).isEqualTo("CUST-APP-001");
        assertThat(response.currency()).isEqualTo("AED");
        assertThat(response.preApprovedLimit()).isEqualByComparingTo("420000");
        assertThat(response.offeredAnnualInterestRate()).isEqualByComparingTo("5.25");
        assertThat(response.recommendedTermMonths()).isEqualTo(60);
        assertThat(response.estimatedMonthlyPayment()).isPositive();
        assertThat(response.hardBureauPullRequired()).isFalse();
        assertThat(response.creditCheckType()).isEqualTo("SOFT_PREQUALIFICATION");
        assertThat(response.issuedDate()).isEqualTo(assessmentDate);
        assertThat(response.expiresOn()).isEqualTo(assessmentDate.plusDays(15));
        assertThat(response.remainingValidityDays()).isEqualTo(15L);
        assertThat(response.status()).isEqualTo("PRE_APPROVED");
        assertThat(response.assessedAt()).isNotNull();
    }

    @Test
    @DisplayName("should default asOfDate to today and active to true when omitted")
    void shouldDefaultAsOfDateAndActiveFlag() {
        GeneratePreApprovedOfferRequest request = new GeneratePreApprovedOfferRequest(
            "  CUST-APP-002  ",
            810,
            LocalDate.of(1988, 1, 10),
            new BigDecimal("30000"),
            BigDecimal.ZERO,
            null,
            null
        );

        PreApprovedOfferResponse response = loanService.generatePreApprovedOffer(request);
        LocalDate today = LocalDate.now();

        assertThat(response.customerId()).isEqualTo("CUST-APP-002");
        assertThat(response.issuedDate()).isEqualTo(today);
        assertThat(response.expiresOn()).isEqualTo(today.plusDays(15));
        assertThat(response.offeredAnnualInterestRate()).isEqualByComparingTo("4.50");
        assertThat(request.toDomainCustomer().getFirstName()).isEmpty();
        assertThat(request.toDomainCustomer().getEmail()).isEmpty();
    }

    @Test
    @DisplayName("should reject inactive or low-score customers during pre-approved evaluation")
    void shouldRejectInactiveCustomer() {
        GeneratePreApprovedOfferRequest inactiveRequest = new GeneratePreApprovedOfferRequest(
            "CUST-APP-003",
            780,
            LocalDate.of(1988, 1, 10),
            new BigDecimal("30000"),
            BigDecimal.ZERO,
            false,
            LocalDate.of(2026, 12, 12)
        );

        assertThatThrownBy(() -> loanService.generatePreApprovedOffer(inactiveRequest))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("not pre-qualified");
    }
}
