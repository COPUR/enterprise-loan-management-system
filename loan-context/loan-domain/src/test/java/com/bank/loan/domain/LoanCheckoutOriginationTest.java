package com.bank.loan.domain;

import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoanCheckoutOriginationTest {

    @Test
    void createShoppingCheckoutLoanShouldEnforce36MonthCapCreateInstallmentsAndEmitCheckoutEvent() {
        Loan loan = Loan.createShoppingCheckoutLoan(
            LoanId.of("LOAN-LN07-001"),
            CustomerId.of("CUST-LN07-001"),
            Money.aed(new BigDecimal("6000.00")),
            InterestRate.of(new BigDecimal("11.00")),
            LoanTerm.ofMonths(36),
            "MERCHANT-HEPSI-01",
            "ORDER-CART-9001",
            "LENDER-PARTNER-A"
        );

        assertThat(loan.getStatus()).isEqualTo(LoanStatus.CREATED);
        assertThat(loan.getLoanTerm().getMonths()).isEqualTo(36);
        assertThat(loan.getRemainingInstallments()).isEqualTo(36);
        assertThat(loan.getCheckoutMerchantId()).isEqualTo("MERCHANT-HEPSI-01");
        assertThat(loan.getCheckoutOrderId()).isEqualTo("ORDER-CART-9001");
        assertThat(loan.getCheckoutLenderId()).isEqualTo("LENDER-PARTNER-A");
        assertThat(loan.getDomainEvents())
            .anySatisfy(e -> assertThat(e).isInstanceOf(LoanCreatedEvent.class))
            .anySatisfy(e -> {
                assertThat(e).isInstanceOf(ShoppingLoanCheckoutCreatedEvent.class);
                ShoppingLoanCheckoutCreatedEvent checkoutEvent = (ShoppingLoanCheckoutCreatedEvent) e;
                assertThat(checkoutEvent.getEventId()).isNotBlank();
                assertThat(checkoutEvent.getOccurredOn()).isNotNull();
                assertThat(checkoutEvent.getLoanId()).isEqualTo(LoanId.of("LOAN-LN07-001"));
                assertThat(checkoutEvent.getCustomerId()).isEqualTo(CustomerId.of("CUST-LN07-001"));
                assertThat(checkoutEvent.getMerchantId()).isEqualTo("MERCHANT-HEPSI-01");
                assertThat(checkoutEvent.getOrderId()).isEqualTo("ORDER-CART-9001");
                assertThat(checkoutEvent.getLenderId()).isEqualTo("LENDER-PARTNER-A");
                assertThat(checkoutEvent.getTermInMonths()).isEqualTo(36);
            });
    }

    @Test
    void createShoppingCheckoutLoanShouldRejectTermsAbove36MonthsOrBlankCheckoutMetadata() {
        assertThatThrownBy(() -> Loan.createShoppingCheckoutLoan(
            LoanId.of("LOAN-LN07-002"),
            CustomerId.of("CUST-LN07-002"),
            Money.aed(new BigDecimal("6000.00")),
            InterestRate.of(new BigDecimal("11.00")),
            LoanTerm.ofMonths(37),
            "MERCHANT-HEPSI-01",
            "ORDER-CART-9002",
            "LENDER-PARTNER-A"
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("36");

        assertThatThrownBy(() -> Loan.createShoppingCheckoutLoan(
            LoanId.of("LOAN-LN07-003"),
            CustomerId.of("CUST-LN07-003"),
            Money.aed(new BigDecimal("6000.00")),
            InterestRate.of(new BigDecimal("11.00")),
            LoanTerm.ofMonths(12),
            " ",
            "ORDER-CART-9003",
            "LENDER-PARTNER-A"
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Merchant");
    }
}
