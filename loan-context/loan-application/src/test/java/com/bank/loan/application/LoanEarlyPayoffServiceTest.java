package com.bank.loan.application;

import com.bank.loan.application.dto.EarlyPayoffQuoteResponse;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.LoanTerm;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.VerifiedEarlyPayoffPayment;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanEarlyPayoffServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @Mock
    private EarlyPayoffPaymentVerificationService paymentVerificationService;

    @InjectMocks
    private LoanManagementService loanService;

    @Test
    void quoteEarlyPayoffShouldReturnQuoteResponse() {
        Loan loan = disbursedLoan("LOAN-SVC-EP-1", "CUST-SVC-EP-1");
        when(loanRepository.findById(LoanId.of("LOAN-SVC-EP-1"))).thenReturn(Optional.of(loan));

        EarlyPayoffQuoteResponse quote = loanService.quoteEarlyPayoff(
            "LOAN-SVC-EP-1",
            loan.getDisbursementDate().plusDays(12)
        );

        assertThat(quote.loanId()).isEqualTo("LOAN-SVC-EP-1");
        assertThat(quote.currency()).isEqualTo("AED");
        assertThat(quote.outstandingPrincipal()).isEqualByComparingTo("12000.00");
        assertThat(quote.totalPayoffAmount()).isGreaterThan(new BigDecimal("12000.00"));
    }

    @Test
    void executeEarlyPayoffShouldVerifyCompletedPaymentSettleReleaseCreditAndMarkConsumed() {
        Loan loan = disbursedLoan("LOAN-SVC-EP-2", "CUST-SVC-EP-2");
        LocalDate settledDate = loan.getDisbursementDate().plusDays(45);
        when(loanRepository.findById(LoanId.of("LOAN-SVC-EP-2"))).thenReturn(Optional.of(loan));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));
        when(paymentVerificationService.findCompletedPayment(
            "PAY-UNVERIFIED", LoanId.of("LOAN-SVC-EP-2"), CustomerId.of("CUST-SVC-EP-2")))
            .thenReturn(Optional.empty());

        assertThatThrownBy(() -> loanService.executeEarlyPayoff("LOAN-SVC-EP-2", "PAY-UNVERIFIED"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Verified completed payment");
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);
        verify(customerCreditService, never()).releaseCredit(any(), any());

        EarlyPayoffQuoteResponse quote = loanService.quoteEarlyPayoff("LOAN-SVC-EP-2", settledDate);
        when(paymentVerificationService.findCompletedPayment(
            "PAY-SVC-EP-2", LoanId.of("LOAN-SVC-EP-2"), CustomerId.of("CUST-SVC-EP-2")))
            .thenReturn(Optional.of(new VerifiedEarlyPayoffPayment(
                "PAY-SVC-EP-2",
                LoanId.of("LOAN-SVC-EP-2"),
                CustomerId.of("CUST-SVC-EP-2"),
                Money.aed(quote.totalPayoffAmount()),
                settledDate,
                true
            )));

        LoanResponse response = loanService.executeEarlyPayoff("LOAN-SVC-EP-2", "PAY-SVC-EP-2");

        assertThat(response.status()).isEqualTo(LoanStatus.FULLY_PAID.name());
        assertThat(response.outstandingBalance()).isEqualByComparingTo("0.00");
        verify(paymentVerificationService).markPaymentConsumed("PAY-SVC-EP-2", LoanId.of("LOAN-SVC-EP-2"));
        verify(customerCreditService).releaseCredit(CustomerId.of("CUST-SVC-EP-2"), loan.getPrincipalAmount());
        verify(loanRepository).save(loan);
    }

    @Test
    void quoteEarlyPayoffShouldThrowWhenLoanMissing() {
        when(loanRepository.findById(LoanId.of("LOAN-MISSING"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> loanService.quoteEarlyPayoff("LOAN-MISSING", null))
            .isInstanceOf(LoanNotFoundException.class);
    }

    private static Loan disbursedLoan(String loanId, String customerId) {
        Loan loan = Loan.createWithInstallments(
            LoanId.of(loanId),
            CustomerId.of(customerId),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("7.50")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        return loan;
    }
}
