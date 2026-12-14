package com.bank.loan.infrastructure.external;

import com.bank.loan.domain.LoanId;
import com.bank.loan.domain.VerifiedEarlyPayoffPayment;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class EarlyPayoffPaymentVerificationAdapterTest {

    @Test
    void adapterShouldFailClosedForUnknownPendingMismatchedOrConsumedPayments() {
        EarlyPayoffPaymentVerificationAdapter adapter = new EarlyPayoffPaymentVerificationAdapter();
        LoanId loanId = LoanId.of("LOAN-EP-ADAPT-1");
        CustomerId customerId = CustomerId.of("CUST-EP-ADAPT-1");
        LocalDate settledOn = LocalDate.of(2026, 12, 15);

        assertThat(adapter.findCompletedPayment("PAY-UNKNOWN", loanId, customerId)).isEmpty();
        assertThat(adapter.findCompletedPayment(" ", loanId, customerId)).isEmpty();
        assertThat(adapter.findCompletedPayment("PAY-UNKNOWN", null, customerId)).isEmpty();

        adapter.registerPayment(new VerifiedEarlyPayoffPayment(
            "PAY-PENDING", loanId, customerId, Money.aed(new BigDecimal("12150.00")), settledOn, false
        ));
        assertThat(adapter.findCompletedPayment("PAY-PENDING", loanId, customerId)).isEmpty();

        VerifiedEarlyPayoffPayment completed = new VerifiedEarlyPayoffPayment(
            "PAY-COMPLETED", loanId, customerId, Money.aed(new BigDecimal("12150.00")), settledOn, true
        );
        adapter.registerPayment(completed);

        assertThat(adapter.findCompletedPayment("PAY-COMPLETED", LoanId.of("LOAN-OTHER"), customerId)).isEmpty();
        assertThat(adapter.findCompletedPayment("PAY-COMPLETED", loanId, CustomerId.of("CUST-OTHER"))).isEmpty();
        assertThat(adapter.findCompletedPayment("PAY-COMPLETED", loanId, customerId)).contains(completed);

        adapter.markPaymentConsumed("PAY-COMPLETED", loanId);
        assertThat(adapter.findCompletedPayment("PAY-COMPLETED", loanId, customerId)).isEmpty();
    }
}
