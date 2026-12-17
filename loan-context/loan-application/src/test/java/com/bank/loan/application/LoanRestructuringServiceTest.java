package com.bank.loan.application;

import com.bank.loan.application.dto.LoanResponse;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanRestructuringServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @InjectMocks
    private LoanManagementService service;

    @Test
    void restructureLoanShouldTransitionStatusAndPersist() {
        Loan loan = Loan.create(
            LoanId.of("LOAN-SVC-RST-001"),
            CustomerId.of("CUST-SVC-001"),
            Money.aed(new BigDecimal("20000.00")),
            InterestRate.of(new BigDecimal("7.5")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();

        when(loanRepository.findById(LoanId.of("LOAN-SVC-RST-001"))).thenReturn(Optional.of(loan));
        when(loanRepository.save(any(Loan.class))).thenAnswer(invocation -> invocation.getArgument(0));

        LoanResponse response = service.restructureLoan(
            "LOAN-SVC-RST-001",
            new BigDecimal("5.25"),
            24,
            "Hardship extension"
        );

        assertThat(response.status()).isEqualTo(LoanStatus.RESTRUCTURED.name());
        assertThat(response.termInMonths()).isEqualTo(24);
        assertThat(response.annualInterestRate()).isEqualByComparingTo("5.25");
        verify(loanRepository).save(loan);
    }

    @Test
    void restructureLoanShouldFailWhenLoanMissing() {
        when(loanRepository.findById(LoanId.of("LOAN-MISSING"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.restructureLoan(
            "LOAN-MISSING",
            new BigDecimal("5.0"),
            18,
            "Extension"
        )).isInstanceOf(LoanNotFoundException.class);
    }
}
