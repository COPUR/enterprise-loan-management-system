package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.EXISTING_HOLD;
import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.INSUFFICIENT;
import static com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome.NEW_HOLD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class InMemoryFundsReservationAdapterTest {

    @Test
    void shouldReserveFundsWhenBalanceIsSufficient() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        FundsReservationOutcome outcome = adapter.reserve("ACC-DEBTOR-001", new BigDecimal("100.00"), "AED", "RES-001");

        assertThat(outcome).isEqualTo(NEW_HOLD);
    }

    @Test
    void shouldRejectReservationWhenBalanceIsInsufficient() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        FundsReservationOutcome outcome = adapter.reserve("ACC-LOW-001", new BigDecimal("100.00"), "AED", "RES-001");

        assertThat(outcome).isEqualTo(INSUFFICIENT);
    }

    @Test
    void shouldReportInsufficientWithoutAccountOrAmount() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        assertThat(adapter.reserve(null, BigDecimal.ONE, "AED", "R1")).isEqualTo(INSUFFICIENT);
        assertThat(adapter.reserve("ACC-LOW-001", null, "AED", "R1")).isEqualTo(INSUFFICIENT);
        assertThatThrownBy(() -> adapter.reserve("ACC-LOW-001", BigDecimal.ONE, "AED", " "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldNotDebitTwiceForSameReservationReference() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1")).isEqualTo(NEW_HOLD);
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1"))
                .as("a repeated reserve reports the hold it did not place")
                .isEqualTo(EXISTING_HOLD);
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("20.00"), "AED", "R2")).isEqualTo(NEW_HOLD);
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R3"))
                .as("exactly 50.00 is held across R1 and R2")
                .isEqualTo(INSUFFICIENT);
    }

    @Test
    void shouldRejectReservationReferenceReusedWithDifferentParameters() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();
        adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1");

        assertThatThrownBy(() -> adapter.reserve("ACC-LOW-001", new BigDecimal("31.00"), "AED", "R1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Funds reservation reference conflict");
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("20.00"), "AED", "R2")).isEqualTo(NEW_HOLD);
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R3"))
                .as("the rejected reuse placed no hold and left R1 in place")
                .isEqualTo(INSUFFICIENT);
    }

    @Test
    void shouldRestoreBalanceOnRelease() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R1")).isEqualTo(NEW_HOLD);
        assertThat(adapter.release("R1")).isTrue();
        assertThat(adapter.release("R1")).as("an already released reference").isFalse();
        assertThat(adapter.release("UNKNOWN")).as("an unknown reference").isFalse();

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R2")).isEqualTo(NEW_HOLD);
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R3"))
                .as("a repeated release credits the balance only once")
                .isEqualTo(INSUFFICIENT);
    }
}
