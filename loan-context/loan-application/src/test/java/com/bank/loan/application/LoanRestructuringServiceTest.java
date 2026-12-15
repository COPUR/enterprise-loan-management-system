package com.bank.loan.application;

import com.bank.loan.application.dto.LoanResponse;
import com.bank.loan.application.dto.RestructureLoanRequest;
import com.bank.loan.domain.InterestRate;
import com.bank.loan.domain.Loan;
import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.LoanRepository;
import com.bank.loan.domain.LoanStatus;
import com.bank.loan.domain.LoanTerm;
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
class LoanRestructuringServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @InjectMocks
    private LoanManagementService loanService;

    @Test
    void restructureLoanShouldPersistUpdatedScheduleAndReturnRestructuredLoan() {
        Loan loan = disbursedLoan("LOAN-SVC-RS-1", "CUST-SVC-RS-1");
        loan.makePayment(Money.aed(new BigDecimal("2000.00")));
        when(loanRepository.findById(LoanId.of("LOAN-SVC-RS-1"))).thenReturn(Optional.of(loan));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        LocalDate restructureDate = loan.getDisbursementDate().plusDays(15);
        LoanResponse response = loanService.restructureLoan(
            "LOAN-SVC-RS-1",
            new RestructureLoanRequest(24, new BigDecimal("6.50"), restructureDate, "Income reduction", "OFFICER-9")
        );

        assertThat(response.status()).isEqualTo(LoanStatus.RESTRUCTURED.name());
        assertThat(response.termInMonths()).isEqualTo(24);
        assertThat(response.annualInterestRate()).isEqualByComparingTo("6.5000");
        assertThat(response.outstandingBalance()).isEqualByComparingTo("10000.00");
        assertThat(response.maturityDate()).isEqualTo(restructureDate.plusMonths(24));
        verify(loanRepository).save(loan);
    }

    @Test
    void restructureLoanShouldThrowNotFoundOrRejectInvalidInputWithoutSaving() {
        when(loanRepository.findById(LoanId.of("LOAN-MISSING"))).thenReturn(Optional.empty());
        assertThatThrownBy(() -> loanService.restructureLoan(
            "LOAN-MISSING",
            new RestructureLoanRequest(18, new BigDecimal("7.00"), LocalDate.now(), "Hardship", "OFFICER-1")
        )).isInstanceOf(LoanNotFoundException.class);

        Loan loan = disbursedLoan("LOAN-SVC-RS-2", "CUST-SVC-RS-2");
        when(loanRepository.findById(LoanId.of("LOAN-SVC-RS-2"))).thenReturn(Optional.of(loan));

        assertThatThrownBy(() -> loanService.restructureLoan(
            "LOAN-SVC-RS-2",
            new RestructureLoanRequest(18, new BigDecimal("7.00"), null, " ", "OFFICER-1")
        )).isInstanceOf(IllegalArgumentException.class);

        verify(loanRepository, never()).save(any());
    }

    private static Loan disbursedLoan(String loanId, String customerId) {
        Loan loan = Loan.createWithInstallments(
            LoanId.of(loanId),
            CustomerId.of(customerId),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("9.50")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        return loan;
    }
}
