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
        assertThat(quote.projectedInterestSavings().getAmount()).isGreaterThan(BigDecimal.ZERO);
    }

    @Test
    void quoteEarlyPayoffShouldComputeSavingsForApiLoansWithoutInstallmentsAndPartialPayments() {
        Loan apiLoan = Loan.create(
            LoanId.of("LOAN-LN12-API"),
            CustomerId.of("CUST-LN12-API"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("12.00")),
            LoanTerm.ofMonths(12)
        );
        apiLoan.approve();
        apiLoan.disburse();

        EarlyPayoffQuote fullBalanceQuote = apiLoan.quoteEarlyPayoff(apiLoan.getDisbursementDate().plusDays(10));
        assertThat(fullBalanceQuote.projectedInterestSavings().getAmount()).isGreaterThan(BigDecimal.ZERO);

        apiLoan.makePayment(Money.aed(new BigDecimal("4000.00")));
        EarlyPayoffQuote partialBalanceQuote = apiLoan.quoteEarlyPayoff(apiLoan.getDisbursementDate().plusDays(10));
        assertThat(partialBalanceQuote.outstandingPrincipal()).isEqualTo(Money.aed(new BigDecimal("8000.00")));
        assertThat(partialBalanceQuote.projectedInterestSavings().getAmount()).isGreaterThan(BigDecimal.ZERO);
        assertThat(partialBalanceQuote.projectedInterestSavings().getAmount())
            .isLessThan(fullBalanceQuote.projectedInterestSavings().getAmount());
    }

    @Test
    void quoteEarlyPayoffShouldHandleZeroInterestSameDayAndThirtyDayAccrualCap() {
        Loan zeroInterest = Loan.createWithInstallments(
            LoanId.of("LOAN-LN12-ZERO"),
            CustomerId.of("CUST-LN12-ZERO"),
            Money.aed(new BigDecimal("6000.00")),
            InterestRate.zero(),
            LoanTerm.ofMonths(6)
        );
        zeroInterest.approve();
        zeroInterest.disburse();

        EarlyPayoffQuote sameDayQuote = zeroInterest.quoteEarlyPayoff(zeroInterest.getDisbursementDate());
        assertThat(sameDayQuote.accruedInterest()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(sameDayQuote.totalPayoffAmount()).isEqualTo(Money.aed(new BigDecimal("6000.00")));
        assertThat(sameDayQuote.projectedInterestSavings()).isEqualTo(Money.aed(new BigDecimal("0.00")));

        Loan cappedInterest = Loan.create(
            LoanId.of("LOAN-LN12-CAP"),
            CustomerId.of("CUST-LN12-CAP"),
            Money.aed(new BigDecimal("12000.00")),
            InterestRate.of(new BigDecimal("10.00")),
            LoanTerm.ofMonths(12)
        );
        cappedInterest.approve();
        cappedInterest.disburse();
        EarlyPayoffQuote day30 = cappedInterest.quoteEarlyPayoff(cappedInterest.getDisbursementDate().plusDays(30));
        EarlyPayoffQuote day45 = cappedInterest.quoteEarlyPayoff(cappedInterest.getDisbursementDate().plusDays(45));
        assertThat(day45.accruedInterest()).isEqualTo(day30.accruedInterest());
    }

    @Test
    void executeEarlyPayoffShouldReconcileInstallmentsMarkFullyPaidEmitEventsAndBlockRepeat() {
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
        EarlyPayoffQuote quote = loan.quoteEarlyPayoff(settlementDate);

        assertThatThrownBy(() -> loan.executeEarlyPayoff(settlementDate, quote.totalPayoffAmount(), " "))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("reference");

        assertThatThrownBy(() -> loan.executeEarlyPayoff(settlementDate, null, "PAY-CONF-001"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Confirmed payment amount");

        assertThatThrownBy(() -> loan.executeEarlyPayoff(
            settlementDate, Money.usd(quote.totalPayoffAmount().getAmount()), "PAY-CONF-001"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("currency");

        assertThatThrownBy(() -> loan.executeEarlyPayoff(
            settlementDate, Money.aed(new BigDecimal("5000.00")), "PAY-CONF-001"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("less than early payoff quote");
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.DISBURSED);

        PaymentResult result = loan.executeEarlyPayoff(
            settlementDate, quote.totalPayoffAmount(), "PAY-CONF-LN12-002");

        assertThat(result.isSuccess()).isTrue();
        assertThat(loan.getStatus()).isEqualTo(LoanStatus.FULLY_PAID);
        assertThat(loan.getOutstandingBalance()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(loan.isFullyPaid()).isTrue();
        assertThat(loan.getRemainingInstallments()).isZero();
        assertThat(loan.getRemainingInstallmentAmount()).isEqualTo(Money.aed(new BigDecimal("0.00")));
        assertThat(loan.getDomainEvents())
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanPaymentMadeEvent.class))
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanFullyPaidEvent.class))
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(LoanEarlyPayoffExecutedEvent.class);
                LoanEarlyPayoffExecutedEvent payoffEvent = (LoanEarlyPayoffExecutedEvent) e;
                assertThat(payoffEvent.getEventId()).isNotBlank();
                assertThat(payoffEvent.getOccurredOn()).isNotNull();
                assertThat(payoffEvent.getLoanId()).isEqualTo(LoanId.of("LOAN-LN12-002"));
                assertThat(payoffEvent.getCustomerId()).isEqualTo(CustomerId.of("CUST-LN12-002"));
                assertThat(payoffEvent.getSettlementDate()).isEqualTo(settlementDate);
                assertThat(payoffEvent.getTotalPayoffAmount().getAmount())
                    .isGreaterThan(new BigDecimal("12000.00"));
                assertThat(payoffEvent.getProjectedInterestSavings().getAmount())
                    .isGreaterThan(BigDecimal.ZERO);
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
