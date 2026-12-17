package com.bank.loan.application;

import com.bank.loan.application.dto.GeneratePreApprovedOfferRequest;
import com.bank.loan.application.dto.PreApprovedOfferResponse;
import com.bank.loan.domain.Customer;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanPaymentCalculator;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanTerm;
import com.bank.loan.domain.PreApprovedOffer;
import com.bank.loan.domain.PreApprovedOfferGeneratedEvent;
import com.bank.loan.domain.PreQualificationRejectedException;
import com.bank.loan.domain.service.LoanEligibilityService;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("LN-11 Pre-Approved Offer Application Service Tests")
class PreApprovedOfferApplicationTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private Clock fixedClock;
    private LoanManagementService loanService;

    @BeforeEach
    void setUp() {
        fixedClock = Clock.fixed(Instant.parse("2026-12-12T08:30:00Z"), ZoneOffset.UTC);
        loanService = new LoanManagementService(
            loanRepository,
            customerCreditService,
            new LoanEligibilityService(),
            eventPublisher,
            fixedClock
        );
    }

    @Test
    @DisplayName("should generate 15-day pre-approved offer, emit domain event, and avoid hard credit reserve")
    void shouldGeneratePreApprovedOfferResponseAndPublishEvent() {
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-APP-001"))).thenReturn(List.of());
        when(customerCreditService.isCustomerActive(CustomerId.of("CUST-APP-001"))).thenReturn(true);
        GeneratePreApprovedOfferRequest request = new GeneratePreApprovedOfferRequest(
            "  CUST-APP-001  ",
            700,
            LocalDate.of(1990, 4, 15),
            new BigDecimal("22000"),
            new BigDecimal("1800")
        );

        PreApprovedOfferResponse response = loanService.generatePreApprovedOffer(request);

        Money expectedPmt = LoanPaymentCalculator.calculateMonthlyPayment(
            Money.aed(response.preApprovedLimit()),
            InterestRate.of(response.offeredAnnualInterestRate()),
            LoanTerm.ofMonths(60)
        );
        assertThat(response.offerId()).startsWith("OFFER-");
        assertThat(response.customerId()).isEqualTo("CUST-APP-001");
        assertThat(response.currency()).isEqualTo("AED");
        assertThat(response.preApprovedLimit()).isLessThanOrEqualTo(PreApprovedOffer.MAX_PRE_APPROVED_LIMIT);
        assertThat(response.offeredAnnualInterestRate()).isEqualByComparingTo("6.00");
        assertThat(response.recommendedTermMonths()).isEqualTo(60);
        assertThat(response.estimatedMonthlyPayment()).isEqualByComparingTo(expectedPmt.getAmount());
        assertThat(response.hardBureauPullRequired()).isFalse();
        assertThat(response.creditCheckType()).isEqualTo("SOFT_PREQUALIFICATION");
        assertThat(response.issuedDate()).isEqualTo(LocalDate.of(2026, 12, 12));
        assertThat(response.expiresOn()).isEqualTo(LocalDate.of(2026, 12, 27));
        assertThat(response.remainingValidityDays()).isEqualTo(15L);
        assertThat(response.status()).isEqualTo("PRE_APPROVED");
        assertThat(response.assessedAt()).isEqualTo(Instant.parse("2026-12-12T08:30:00Z"));

        ArgumentCaptor<Object> eventCaptor = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue()).isInstanceOf(PreApprovedOfferGeneratedEvent.class);
        PreApprovedOfferGeneratedEvent published = (PreApprovedOfferGeneratedEvent) eventCaptor.getValue();
        assertThat(published.getOfferId()).isEqualTo(response.offerId());
        assertThat(published.isHardBureauImpact()).isFalse();

        verify(customerCreditService).isCustomerActive(CustomerId.of("CUST-APP-001"));
        verifyNoMoreInteractions(customerCreditService);
    }

    @Test
    @DisplayName("should reject when customer already holds three active loans in repository")
    void shouldRejectWhenCustomerHasMaximumActiveLoans() {
        Loan activeLoan1 = activeDisbursedLoan("CUST-APP-MAX", "LOAN-1");
        Loan activeLoan2 = activeDisbursedLoan("CUST-APP-MAX", "LOAN-2");
        Loan activeLoan3 = activeDisbursedLoan("CUST-APP-MAX", "LOAN-3");
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-APP-MAX")))
            .thenReturn(List.of(activeLoan1, activeLoan2, activeLoan3));

        GeneratePreApprovedOfferRequest request = new GeneratePreApprovedOfferRequest(
            "CUST-APP-MAX",
            800,
            LocalDate.of(1988, 1, 10),
            new BigDecimal("30000"),
            BigDecimal.ZERO
        );

        assertThatThrownBy(() -> loanService.generatePreApprovedOffer(request))
            .isInstanceOf(PreQualificationRejectedException.class)
            .hasMessageContaining("maximum active loan");
        verifyNoInteractions(eventPublisher);
        verifyNoInteractions(customerCreditService);
    }

    @Test
    @DisplayName("should reject inactive or unknown customer using real customer active status lookup")
    void shouldRejectInactiveOrUnknownCustomer() {
        when(loanRepository.findByCustomerId(CustomerId.of("CUST-INACTIVE"))).thenReturn(List.of());
        when(customerCreditService.isCustomerActive(CustomerId.of("CUST-INACTIVE"))).thenReturn(false);

        GeneratePreApprovedOfferRequest request = new GeneratePreApprovedOfferRequest(
            "CUST-INACTIVE",
            780,
            LocalDate.of(1988, 1, 10),
            new BigDecimal("25000"),
            BigDecimal.ZERO
        );

        assertThatThrownBy(() -> loanService.generatePreApprovedOffer(request))
            .isInstanceOf(PreQualificationRejectedException.class)
            .hasMessageContaining("not pre-qualified");
        verify(customerCreditService).isCustomerActive(CustomerId.of("CUST-INACTIVE"));
        verifyNoInteractions(eventPublisher);
    }

    private static Loan activeDisbursedLoan(String customerId, String loanId) {
        Loan loan = Loan.create(
            LoanId.of(loanId),
            CustomerId.of(customerId),
            Money.aed(new BigDecimal("25000")),
            InterestRate.of(new BigDecimal("6.00")),
            LoanTerm.ofMonths(24)
        );
        loan.approve();
        loan.disburse();
        return loan;
    }
}
