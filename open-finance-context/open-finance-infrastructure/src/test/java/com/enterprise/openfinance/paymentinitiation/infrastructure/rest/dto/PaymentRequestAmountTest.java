package com.enterprise.openfinance.paymentinitiation.infrastructure.rest.dto;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class PaymentRequestAmountTest {

    /** The published fact never carries exponent notation (XD-01), so the API does not accept it either. */
    @ParameterizedTest
    @ValueSource(strings = {"1E+2", "1e2", "1.5E-3", "100E0"})
    void shouldRejectExponentNotation(String amount) {
        assertThatThrownBy(() -> new PaymentRequest.Amount(amount, "AED").asBigDecimal())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("InstructedAmount.Amount must be a plain decimal without an exponent");
    }

    @Test
    void shouldParseAPlainDecimalWithoutRounding() {
        assertThat(new PaymentRequest.Amount("999999999999999.9999", "AED").asBigDecimal())
                .hasToString("999999999999999.9999");
    }

    @Test
    void shouldKeepRejectingANonDecimal() {
        assertThatThrownBy(() -> new PaymentRequest.Amount("ten", "AED").asBigDecimal())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("InstructedAmount.Amount must be a valid decimal");
    }
}
