package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanRestructuringTest {

    @Test
    void restructureShouldRebuildUnpaidScheduleExtendMaturityAndEmitEventWhenApproved() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN14-001"),
            CustomerId.of("CUST-LN14-001"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("10.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        loan.clearDomainEvents();

        LocalDate restructureDate = loan.getDisbursementDate().plusDays(45);
        LoanTerm extendedTerm = LoanTerm.ofMonths(24);
        InterestRate hardshipRate = InterestRate.of(new BigDecimal("7.50"));

        LoanRestructuredEvent event = loan.restructure(
            extendedTerm,
            hardshipRate,
            restructureDate,
            "Temporary income hardship",
            "LOAN_OFFICER_42"
        );

        assertThat(loan.getLoanTerm()).isEqualTo(extendedTerm);
        assertThat(loan.getInterestRate()).isEqualTo(hardshipRate);
        assertThat(loan.getMaturityDate()).isEqualTo(restructureDate.plusMonths(24));
        assertThat(loan.getRemainingInstallments()).isEqualTo(24);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("12000.00")));
        assertThat(event.getLoanId()).isEqualTo(LoanId.of("LOAN-LN14-001"));
        assertThat(event.getPreviousTerm()).isEqualTo(LoanTerm.ofMonths(12));
        assertThat(event.getNewTerm()).isEqualTo(extendedTerm);
        assertThat(event.getApprovedBy()).isEqualTo("LOAN_OFFICER_42");
        assertThat(loan.getDomainEvents()).contains(event);
    }

    @Test
    void restructureShouldRejectNonActiveLoanMissingHumanApprovalOrInvalidPolicy() {
        Loan pendingLoan = Loan.create(
            LoanId.of("LOAN-LN14-002"),
            CustomerId.of("CUST-LN14-002"),
            Money.aed(new BigDecimal("10000.00")),
            InterestRate.of(new BigDecimal("8.00")),
            LoanTerm.ofMonths(12)
        );

        assertThatThrownBy(() -> pendingLoan.restructure(
            LoanTerm.ofMonths(18),
            InterestRate.of(new BigDecimal("6.50")),
            LocalDate.now(),
            "Hardship",
            "OFFICER-1"
        )).isInstanceOf(IllegalStateException.class);

        pendingLoan.approve();
        pendingLoan.disburse();

        assertThatThrownBy(() -> pendingLoan.restructure(
            LoanTerm.ofMonths(18),
            InterestRate.of(new BigDecimal("6.50")),
            LocalDate.now(),
            "Hardship",
            " "
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("approval");
    }

    @Test
    void makePaymentShouldMarkRestructuredInstallmentsPaidAndKeepScheduleInSync() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN14-003"),
            CustomerId.of("CUST-LN14-003"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("10.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();

        loan.restructure(
            LoanTerm.ofMonths(24),
            InterestRate.of(new BigDecimal("7.50")),
            loan.getDisbursementDate().plusDays(1),
            "Income adjustment",
            "LOAN_OFFICER_42"
        );
        Money firstInstallmentAmount = loan.getInstallments().get(0).getAmount();
        assertThat(loan.getRemainingInstallments()).isEqualTo(24);

        loan.makePayment(firstInstallmentAmount);

        assertThat(loan.getInstallments().get(0).isPaid()).isTrue();
        assertThat(loan.getRemainingInstallments()).isEqualTo(23);
        assertThat(loan.getOverdueInstallments()).isEmpty();

        // Paying off remaining balance settles the rest of the rescheduled installments
        loan.makePayment(loan.getOutstandingBalance());
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.FULLY_PAID);
        assertThat(loan.getRemainingInstallments()).isZero();
        assertThat(loan.isFullyPaid()).isTrue();
    }
}
