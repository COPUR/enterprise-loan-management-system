package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanEarlyPayoffQuoteTest {

    @Test
    void quoteEarlyPayoffShouldComputeBalanceAccruedInterestAndProjectedSavings() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN12-001"),
            CustomerId.of("CUST-LN12-001"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("12.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();

        LocalDate quoteDate = loan.getDisbursementDate().plusDays(15);
        EarlyPayoffQuote quote = loan.quoteEarlyPayoff(quoteDate);

        assertThat(quote.loanId()).isEqualTo(LoanId.of("LOAN-LN12-001"));
        assertThat(quote.quoteDate()).isEqualTo(quoteDate);
        assertThat(quote.validUntil()).isEqualTo(quoteDate.plusDays(15));
        assertThat(quote.outstandingPrincipal()).isEqualTo(Money.aed(new BigDecimal("12000.00")));
        assertThat(quote.accruedInterest().getAmount()).isGreaterThan(BigDecimal.ZERO);
        assertThat(quote.earlySettlementFee()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(quote.totalPayoffAmount().getAmount())
            .isGreaterThan(quote.outstandingPrincipal().getAmount());
        assertThat(quote.projectedInterestSavings().getAmount())
            .isGreaterThanOrEqualTo(BigDecimal.ZERO);
    }

    @Test
    void executeEarlyPayoffShouldMarkFullyPaidEmitEventsAndBlockSecondSettlement() {
        Loan loan = Loan.createWithInstallments(
            LoanId.of("LOAN-LN12-002"),
            CustomerId.of("CUST-LN12-002"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("9.00")),
            LoanTerm.ofMonths(12)
        );
        loan.approve();
        loan.disburse();
        loan.clearDomainEvents();

        LocalDate settlementDate = loan.getDisbursementDate().plusDays(10);
        PaymentResult result = loan.executeEarlyPayoff(settlementDate);

        assertThat(result.isSuccess()).isTrue();
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.FULLY_PAID);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(loan.getDomainEvents())
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanPaymentMadeEvent.class))
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanFullyPaidEvent.class))
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanEarlyPayoffExecutedEvent.class);
                LoanEarlyPayoffExecutedEvent payoffEvent = (LoanEarlyPayoffExecutedEvent) e;
                assertThat(payoffEvent.getLoanId()).isEqualTo(LoanId.of("LOAN-LN12-002"));
                assertThat(payoffEvent.getCustomerId()).isEqualTo(CustomerId.of("CUST-LN12-002"));
                assertThat(payoffEvent.getSettlementDate()).isEqualTo(settlementDate);
                assertThat(payoffEvent.getTotalPayoffAmount().getAmount())
                    .isGreaterThan(new BigDecimal("12000.00"));
            });

        assertThatThrownBy(() -> loan.quoteEarlyPayoff(settlementDate.plusDays(1)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("early payoff");
    }

    @Test
    void quoteEarlyPayoffShouldValidateStateAndDates() {
        Loan pendingLoan = Loan.create(
            LoanId.of("LOAN-LN12-003"),
            CustomerId.of("CUST-LN12-003"),
            Money.aed(new BigDecimal("10000.00")),
            InterestRate.of(new BigDecimal("8.00")),
            LoanTerm.ofMonths(12)
        );

        assertThatThrownBy(() -> pendingLoan.quoteEarlyPayoff(LocalDate.now()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("early payoff");

        pendingLoan.approve();
        pendingLoan.disburse();

        assertThatThrownBy(() -> pendingLoan.quoteEarlyPayoff(null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Quote date");

        assertThatThrownBy(() -> pendingLoan.quoteEarlyPayoff(pendingLoan.getDisbursementDate().minusDays(1)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("precede");
    }
}
