package com.enterprise.openfinance.paymentinitiation.infrastructure.funds;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class InMemoryFundsReservationAdapterTest {

    @Test
    void shouldReserveFundsWhenBalanceIsSufficient() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        boolean reserved = adapter.reserve("ACC-DEBTOR-001", new BigDecimal("100.00"), "AED", "RES-001");

        assertThat(reserved).isTrue();
    }

    @Test
    void shouldRejectReservationWhenBalanceIsInsufficient() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        boolean reserved = adapter.reserve("ACC-LOW-001", new BigDecimal("100.00"), "AED", "RES-001");

        assertThat(reserved).isFalse();
    }

    @Test
    void shouldNotDebitTwiceForSameReservationReference() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1")).isTrue();
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1")).isTrue();
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("20.00"), "AED", "R2")).isTrue();
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R3"))
                .as("exactly 50.00 is held across R1 and R2")
                .isFalse();
    }

    @Test
    void shouldRejectReservationReferenceReusedWithDifferentParameters() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();
        adapter.reserve("ACC-LOW-001", new BigDecimal("30.00"), "AED", "R1");

        assertThatThrownBy(() -> adapter.reserve("ACC-LOW-001", new BigDecimal("31.00"), "AED", "R1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Funds reservation reference conflict");
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("20.00"), "AED", "R2")).isTrue();
    }

    @Test
    void shouldRestoreBalanceOnRelease() {
        InMemoryFundsReservationAdapter adapter = new InMemoryFundsReservationAdapter();

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R1")).isTrue();
        adapter.release("R1");
        adapter.release("R1");
        adapter.release("UNKNOWN");

        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("50.00"), "AED", "R2")).isTrue();
        assertThat(adapter.reserve("ACC-LOW-001", new BigDecimal("0.01"), "AED", "R3"))
                .as("a repeated release credits the balance only once")
                .isFalse();
    }
}
