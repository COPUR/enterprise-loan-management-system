package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanRestructuringTest {

    @Test
    void restructureShouldUpdateTermsRegenerateInstallmentsAndEmitEvent() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-RST-001"),
            CustomerId.of("CUST-RST-001"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("8.0")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        loan.makePayment(Money.aed(new BigDecimal("2000.00")));
        loan.clearDomainEvents();

        LoanTerm previousTerm = loan.getLoanTerm();
        InterestRate newRate = InterestRate.of(new BigDecimal("5.5"));
        LoanTerm newTerm = LoanTerm.ofMonths(24);

        loan.restructure(newRate, newTerm, "Customer cashflow relief");

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RESTRUCTURED);
        assertThat(loan.getInterestRate()).isEqualTo(newRate);
        assertThat(loan.getLoanTerm()).isEqualTo(newTerm);
        assertThat(loan.getLoanTerm()).isNotEqualTo(previousTerm);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("10000.00")));
        assertThat(loan.getInstallments()).hasSize(24);
        assertThat(loan.calculateMonthlyPayment()).isEqualTo(loan.getInstallments().get(0).getAmount());
        assertThat(loan.calculateMonthlyPayment().getAmount()).isLessThan(new BigDecimal("500.00"));
        assertThat(loan.getTotalInterest().getAmount()).isGreaterThan(BigDecimal.ZERO);
        assertThat(loan.getDomainEvents())
            .anySatisfy(event -> {
                assertThat(event).isInstanceOf(LoanRestructuredEvent.class);
                LoanRestructuredEvent restructured = (LoanRestructuredEvent) event;
                assertThat(restructured.getLoanId()).isEqualTo(LoanId.of("LOAN-RST-001"));
                assertThat(restructured.getCustomerId()).isEqualTo(CustomerId.of("CUST-RST-001"));
                assertThat(restructured.getNewTermMonths()).isEqualTo(24);
                assertThat(restructured.getReason()).isEqualTo("Customer cashflow relief");
            });

        Loan rehydratedWithoutSchedule = Loan.rehydrate(
            loan.getId(),
            loan.getCustomerId(),
            loan.getPrincipalAmount(),
            loan.getInterestRate(),
            loan.getLoanTerm(),
            LoanStatus.RESTRUCTURED,
            loan.getApplicationDate(),
            loan.getApprovalDate(),
            loan.getDisbursementDate(),
            loan.getMaturityDate(),
            loan.getOutstandingBalance(),
            java.util.List.of(),
            loan.getCreatedAt(),
            loan.getUpdatedAt(),
            2L
        );
        assertThat(rehydratedWithoutSchedule.getVersion()).isEqualTo(2L);
        assertThat(rehydratedWithoutSchedule.calculateMonthlyPayment())
            .isEqualTo(loan.getInstallments().get(0).getAmount());

        LoanInstallment paidInstallment = LoanInstallment.create(
            loan.getId(),
            loan.getCustomerId(),
            1,
            Money.aed(new BigDecimal("500.00")),
            loan.getApplicationDate().plusMonths(1)
        );
        paidInstallment.makePayment(Money.aed(new BigDecimal("500.00")));
        LoanInstallment rehydratedInstallment = LoanInstallment.rehydrate(
            paidInstallment.getLoanId(),
            paidInstallment.getCustomerId(),
            paidInstallment.getInstallmentNumber(),
            paidInstallment.getAmount(),
            paidInstallment.getDueDate(),
            paidInstallment.getPaidAmount(),
            paidInstallment.getPaidDate(),
            paidInstallment.getStatus()
        );
        assertThat(rehydratedInstallment.getStatus()).isEqualTo(InstallmentStatus.PAID);
        assertThat(rehydratedInstallment.getPaidAmount()).isEqualTo(Money.aed(new BigDecimal("500.00")));
        assertThat(rehydratedInstallment.getPaidDate()).isNotNull();
    }

    @Test
    void restructureShouldRejectNonPayableOrInvalidInputs() {
        Loan created = Loan.create(
            LoanId.of("LOAN-RST-002"),
            CustomerId.of("CUST-RST-002"),
            Money.aed(new BigDecimal("10000.00")),
            InterestRate.of(new BigDecimal("6.0")),
            LoanTerm.ofMonths(12)
        );

        assertThatThrownBy(() -> created.restructure(
            InterestRate.of(new BigDecimal("5.0")),
            LoanTerm.ofMonths(18),
            "Relief"
        )).isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("cannot be restructured");

        created.approve();
        created.disburse();
        assertThatThrownBy(() -> created.restructure(
            InterestRate.of(new BigDecimal("5.0")),
            LoanTerm.ofMonths(18),
            " "
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void restructuredMonthlyPaymentAndTotalInterestShouldStayStableAcrossPartialAndFullPayments() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-RST-J4-STABLE"),
            CustomerId.of("CUST-RST-J4-STABLE"),
            Money.aed(new BigDecimal("36000.00")),
            InterestRate.of(new BigDecimal("9.0")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        // Partial payment before restructure reduces outstanding balance to 30,000.00
        loan.makePayment(Money.aed(new BigDecimal("6000.00")));
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("30000.00")));

        loan.restructure(
            InterestRate.of(new BigDecimal("6.0")),
            LoanTerm.ofMonths(24),
            "Post-partial-payment restructure"
        );

        Money expectedMonthlyPayment = loan.getInstallments().get(0).getAmount();
        Money expectedTotalInterest = loan.getTotalInstallmentAmount()
            .subtract(Money.aed(new BigDecimal("30000.00")));
        assertThat(loan.calculateMonthlyPayment()).isEqualTo(expectedMonthlyPayment);
        assertThat(loan.getTotalInterest()).isEqualTo(expectedTotalInterest);

        // Partial payment after restructure must not inflate getTotalInterest()
        loan.makePayment(Money.aed(new BigDecimal("5000.00")));
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.RESTRUCTURED);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("25000.00")));
        assertThat(loan.calculateMonthlyPayment()).isEqualTo(expectedMonthlyPayment);
        assertThat(loan.getTotalInterest()).isEqualTo(expectedTotalInterest);

        // Full payoff after restructure transitions status to FULLY_PAID without reverting basis to 36,000
        loan.makePayment(Money.aed(new BigDecimal("25000.00")));
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.FULLY_PAID);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(loan.calculateMonthlyPayment()).isEqualTo(expectedMonthlyPayment);
        assertThat(loan.getTotalInterest()).isEqualTo(expectedTotalInterest);

        // Rehydrated loan without installments still uses persisted restructuredPrincipal basis
        Loan rehydratedPaidAfterRestructure = Loan.rehydrate(
            loan.getId(),
            loan.getCustomerId(),
            loan.getPrincipalAmount(),
            loan.getInterestRate(),
            loan.getLoanTerm(),
            LoanStatus.FULLY_PAID,
            loan.getApplicationDate(),
            loan.getApprovalDate(),
            loan.getDisbursementDate(),
            loan.getMaturityDate(),
            Money.aed(new BigDecimal("0.00")),
            java.util.List.of(),
            loan.getCreatedAt(),
            loan.getUpdatedAt(),
            3L,
            Money.aed(new BigDecimal("30000.00"))
        );
        assertThat(rehydratedPaidAfterRestructure.calculateMonthlyPayment()).isEqualTo(expectedMonthlyPayment);
        assertThat(rehydratedPaidAfterRestructure.getRestructuredPrincipal())
            .isEqualTo(Money.aed(new BigDecimal("30000.00")));
    }
}
