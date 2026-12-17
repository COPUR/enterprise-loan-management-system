package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanDunningTest {

    @Test
    void recordDunningShouldAssessOverdueInstallmentsAndEscalatePastThirtyDays() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN13-001"),
            CustomerId.of("CUST-LN13-001"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("8.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        loan.clearDomainEvents();

        LocalDate firstDueDate = loan.getInstallments().get(0).getDueDate();
        DunningAssessment onTime = loan.assessDunning(firstDueDate);
        assertThat(onTime.overdueInstallmentCount()).isZero();
        assertThat(onTime.daysPastDue()).isZero();

        LocalDate day20PastDue = firstDueDate.plusDays(20);
        DunningAssessment reminder = loan.recordDunningAction(
            day20PastDue, DunningAction.REMINDER, "First SMS/email reminder", day20PastDue);
        assertThat(reminder.overdueInstallmentCount()).isGreaterThanOrEqualTo(1);
        assertThat(reminder.daysPastDue()).isEqualTo(20);
        assertThat(reminder.overdueAmount().getAmount()).isGreaterThan(BigDecimal.ZERO);
        assertThat(reminder.action()).isEqualTo(DunningAction.REMINDER);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);

        DunningAssessment finalNotice = loan.recordDunningAction(
            day20PastDue, DunningAction.FINAL_NOTICE, "Final collections warning", day20PastDue);
        assertThat(finalNotice.action()).isEqualTo(DunningAction.FINAL_NOTICE);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);
        assertThat(loan.getDomainEvents())
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanDunningRecordedEvent.class);
                LoanDunningRecordedEvent evt = (LoanDunningRecordedEvent) e;
                assertThat(evt.getEventId()).isNotBlank();
                assertThat(evt.getOccurredOn()).isNotNull();
                assertThat(evt.getLoanId()).isEqualTo(LoanId.of("LOAN-LN13-001"));
                assertThat(evt.getCustomerId()).isEqualTo(CustomerId.of("CUST-LN13-001"));
                assertThat(evt.getAssessmentDate()).isEqualTo(day20PastDue);
                assertThat(evt.getDaysPastDue()).isEqualTo(20);
                assertThat(evt.getOverdueAmount().getAmount()).isGreaterThan(BigDecimal.ZERO);
                assertThat(evt.getNotes()).isNotBlank();
            });

        loan.clearDomainEvents();
        LocalDate day35PastDue = firstDueDate.plusDays(35);
        DunningAssessment escalated = loan.recordDunningAction(
            day35PastDue, DunningAction.DEFAULT_ESCALATION, "30+ DPD escalation", day35PastDue);
        assertThat(escalated.daysPastDue()).isEqualTo(35);
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DEFAULTED);
        assertThat(loan.getDomainEvents())
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanDunningRecordedEvent.class);
                assertThat(((LoanDunningRecordedEvent) e).getResultingStatus()).isEqualTo(LoanStatus.DEFAULTED);
                assertThat(((LoanDunningRecordedEvent) e).getAction()).isEqualTo(DunningAction.DEFAULT_ESCALATION);
            });
    }

    @Test
    void assessAndRecordShouldSupportMaturityFallbackWithoutInstallments() {
        Loan apiLoan = Loan.create(
            LoanId.of("LOAN-LN13-API"),
            CustomerId.of("CUST-LN13-API"),
            Money.aed(new BigDecimal("10000.00")),
            InterestRate.of(new BigDecimal("6.00")),
            LoanTerm.ofMonths(12)
        );
        apiLoan.approve();
        apiLoan.disburse();

        // Read-only assessment before maturity derives installment arrears even when schedule is empty
        LocalDate preMaturityDue12 = apiLoan.getApplicationDate().plusMonths(1).plusDays(12);
        DunningAssessment preMaturity = apiLoan.assessDunning(preMaturityDue12);
        assertThat(preMaturity.overdueInstallmentCount()).isEqualTo(1);
        assertThat(preMaturity.daysPastDue()).isEqualTo(12);
        assertThat(preMaturity.overdueAmount().getAmount()).isGreaterThan(BigDecimal.ZERO);

        LocalDate pastMaturity = apiLoan.getMaturityDate().plusDays(16);
        DunningAssessment assessment = apiLoan.assessDunning(pastMaturity);
        assertThat(assessment.overdueInstallmentCount()).isEqualTo(1);
        assertThat(assessment.daysPastDue()).isEqualTo(16);
        assertThat(assessment.overdueAmount()).isEqualTo(Money.aed(new BigDecimal("10000.00")));

        DunningAssessment noticed = apiLoan.recordDunningAction(
            pastMaturity, DunningAction.FINAL_NOTICE, "Post-maturity final notice", pastMaturity);
        assertThat(noticed.action()).isEqualTo(DunningAction.FINAL_NOTICE);
    }

    @Test
    void recordDunningShouldRejectInvalidStatesInputsAndThresholds() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN13-002"),
            CustomerId.of("CUST-LN13-002"),
            Money.aed(new BigDecimal("10000.00")),
            InterestRate.of(new BigDecimal("6.00")),
            LoanTerm.ofMonths(12)
        );
        assertThatThrownBy(() -> loan.recordDunningAction(LocalDate.now(), DunningAction.REMINDER, "Not disbursed"))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("dunning");

        loan.approve();
        loan.disburse();
        LocalDate firstDueDate = loan.getInstallments().get(0).getDueDate();

        assertThatThrownBy(() -> loan.assessDunning(null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Assessment date");

        assertThatThrownBy(() -> loan.recordDunningAction(null, DunningAction.REMINDER, "Null date"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Assessment date");

        assertThatThrownBy(() -> loan.recordDunningAction(
            firstDueDate, DunningAction.DEFAULT_ESCALATION, "Future date rejected"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("future");
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);

        assertThatThrownBy(() -> loan.recordDunningAction(firstDueDate, null, "Null action", firstDueDate))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("action");

        assertThatThrownBy(() -> loan.recordDunningAction(firstDueDate, DunningAction.REMINDER, " ", firstDueDate))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("notes");

        assertThatThrownBy(() -> loan.recordDunningAction(firstDueDate, DunningAction.REMINDER, "Too early", firstDueDate))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("overdue");

        assertThatThrownBy(() -> loan.recordDunningAction(
            firstDueDate.plusDays(10), DunningAction.FINAL_NOTICE, "Under 15 DPD", firstDueDate.plusDays(10)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("15");

        assertThatThrownBy(() -> loan.recordDunningAction(
            firstDueDate.plusDays(20), DunningAction.DEFAULT_ESCALATION, "Under 30 DPD", firstDueDate.plusDays(20)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("30");

        // Non-payable loans (CREATED / APPROVED / CANCELLED) and paid loans must never report overdue installments
        Loan createdLoan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN13-NONPAYABLE"),
            CustomerId.of("CUST-LN13-NONPAYABLE"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("8.00")),
            LoanTerm.ofMonths(12)
        );
        LocalDate futureCheckDate = createdLoan.getInstallments().get(0).getDueDate().plusDays(40);
        assertThat(createdLoan.assessDunning(futureCheckDate).overdueInstallmentCount()).isZero();

        createdLoan.approve();
        createdLoan.disburse();
        Money firstInstallmentAmount = createdLoan.getInstallments().get(0).getAmount();
        createdLoan.makePayment(firstInstallmentAmount);
        assertThat(createdLoan.assessDunning(createdLoan.getInstallments().get(0).getDueDate().plusDays(20))
            .overdueInstallmentCount()).isZero();

        createdLoan.makePayment(createdLoan.getOutstandingBalance());
        assertThat(createdLoan.getStatus()).isEqualTo(LoanStatus.FULLY_PAID);
        assertThat(createdLoan.assessDunning(futureCheckDate).overdueInstallmentCount()).isZero();
    }
}
