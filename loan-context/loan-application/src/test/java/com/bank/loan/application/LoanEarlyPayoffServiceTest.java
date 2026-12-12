package com.bank.loan.application;

import com.bank.loan.application.dto.EarlyPayoffQuoteResponse;
import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.LoanTerm;
import com.bank.loan.domain.LoanRepository;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanEarlyPayoffServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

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
    void executeEarlyPayoffShouldSettleLoanReleaseCreditAndPersist() {
        Loan loan = disbursedLoan("LOAN-SVC-EP-2", "CUST-SVC-EP-2");
        when(loanRepository.findById(LoanId.of("LOAN-SVC-EP-2"))).thenReturn(Optional.of(loan));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        assertThatThrownBy(() -> loanService.executeEarlyPayoff(
            "LOAN-SVC-EP-2", LocalDate.now(), Money.aed(new BigDecimal("100.00")), "PAY-SHORT"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("less than early payoff quote");
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);

        EarlyPayoffQuoteResponse quote = loanService.quoteEarlyPayoff("LOAN-SVC-EP-2", LocalDate.now());
        LoanResponse response = loanService.executeEarlyPayoff(
            "LOAN-SVC-EP-2",
            LocalDate.now(),
            Money.aed(quote.totalPayoffAmount()),
            "PAY-SVC-EP-2"
        );

        assertThat(response.status()).isEqualTo(LoanStatus.FULLY_PAID.name());
        assertThat(response.outstandingBalance()).isEqualByComparingTo("0.00");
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
