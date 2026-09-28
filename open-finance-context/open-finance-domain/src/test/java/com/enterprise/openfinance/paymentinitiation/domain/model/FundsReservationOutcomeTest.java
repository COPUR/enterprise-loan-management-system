package com.enterprise.openfinance.paymentinitiation.domain.model;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class FundsReservationOutcomeTest {

    @Test
    void shouldTreatNewAndExistingHoldsAsHeldAndInsufficientAsNotHeld() {
        assertThat(FundsReservationOutcome.NEW_HOLD.isHeld()).isTrue();
        assertThat(FundsReservationOutcome.EXISTING_HOLD.isHeld()).isTrue();
        assertThat(FundsReservationOutcome.INSUFFICIENT.isHeld()).isFalse();
    }
}
