package com.bank.loan.application;

import com.bank.loan.application.dto.DunningAssessmentResponse;
import com.bank.loan.domain.DunningAction;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoanDunningServiceTest {

    @Mock
    private LoanRepository loanRepository;

    @Mock
    private CustomerCreditService customerCreditService;

    @InjectMocks
    private LoanManagementService loanService;

    @Test
    void assessDunningAndRecordActionShouldPersistAndReturnAssessment() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-SVC-DN-1"),
            CustomerId.of("CUST-SVC-DN-1"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("8.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        LocalDate day32PastDue = loan.getInstallments().get(0).getDueDate().plusDays(32);

        when(loanRepository.findById(LoanId.of("LOAN-SVC-DN-1"))).thenReturn(Optional.of(loan));
        when(loanRepository.save(any(Loan.class))).thenAnswer(inv -> inv.getArgument(0));

        DunningAssessmentResponse status = loanService.assessDunning("LOAN-SVC-DN-1", day32PastDue);
        assertThat(status.overdueInstallmentCount()).isEqualTo(2);
        assertThat(status.daysPastDue()).isEqualTo(32);
        assertThat(status.currency()).isEqualTo("AED");

        DunningAssessmentResponse recorded = loanService.recordDunningAction(
            "LOAN-SVC-DN-1",
            day32PastDue,
            DunningAction.DEFAULT_ESCALATION,
            "Escalating overdue loan to DEFAULTED"
        );
        assertThat(recorded.loanStatus()).isEqualTo(LoanStatus.DEFAULTED.name());
        assertThat(recorded.action()).isEqualTo(DunningAction.DEFAULT_ESCALATION);
        verify(loanRepository).save(loan);
    }

    @Test
    void dunningShouldThrowNotFoundWhenMissing() {
        when(loanRepository.findById(LoanId.of("LOAN-MISSING"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> loanService.assessDunning("LOAN-MISSING", null))
            .isInstanceOf(LoanNotFoundException.class);
        assertThatThrownBy(() -> loanService.recordDunningAction("LOAN-MISSING", null, DunningAction.REMINDER, "Check"))
            .isInstanceOf(LoanNotFoundException.class);
    }
}
