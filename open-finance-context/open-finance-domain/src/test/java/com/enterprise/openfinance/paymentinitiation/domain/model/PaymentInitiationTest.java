package com.enterprise.openfinance.paymentinitiation.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentInitiationTest {

    @Test
    void shouldCreatePaymentInitiationWhenValid() {
        PaymentInitiation initiation = new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                LocalDate.parse("2026-02-15")
        );

        assertThat(initiation.instructionIdentification()).isEqualTo("INSTR-001");
        assertThat(initiation.endToEndIdentification()).isEqualTo("E2E-001");
        assertThat(initiation.instructedAmount()).isEqualByComparingTo("100.00");
        assertThat(initiation.currency()).isEqualTo("AED");
        assertThat(initiation.creditorAccountIdentification()).isEqualTo("AE120001000000123456789");
        assertThat(initiation.creditorName()).isEqualTo("Vendor LLC");
    }

    /**
     * payment_transaction.amount is NUMERIC(19,4) and authoritative (HLD 7.1); the published fact must
     * equal it numerically (UAE-C05). A value the column would round is rejected, never rounded.
     */
    @ParameterizedTest
    @ValueSource(strings = {"1.23456", "0.00001", "100.00001"})
    void shouldRejectAnAmountWithMoreThanFourDecimalPlaces(String amount) {
        assertThatThrownBy(() -> initiation(new BigDecimal(amount)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("instructedAmount must have at most 4 decimal places");
    }

    @ParameterizedTest
    @ValueSource(strings = {"1E+16", "1000000000000000", "1000000000000000.0001"})
    void shouldRejectAnAmountWithMoreThanFifteenIntegerDigits(String amount) {
        assertThatThrownBy(() -> initiation(new BigDecimal(amount)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("instructedAmount must have at most 15 integer digits");
    }

    @ParameterizedTest
    @ValueSource(strings = {"999999999999999.9999", "100.10", "0.0001", "1.23450", "1E+3", "123456789012345.6789"})
    void shouldAcceptEveryAmountTheAuthoritativeColumnHoldsExactly(String amount) {
        assertThat(initiation(new BigDecimal(amount)).instructedAmount()).isEqualByComparingTo(amount);
    }

    private static PaymentInitiation initiation(BigDecimal amount) {
        return new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                amount,
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        );
    }

    @Test
    void shouldRejectInvalidInitiationData() {
        assertThatThrownBy(() -> new PaymentInitiation(
                " ",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("instructionIdentification is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                " ",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("endToEndIdentification is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                " ",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("debtorAccountId is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("0.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("instructedAmount must be greater than zero");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                " ",
                "IBAN",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("currency is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                " ",
                "AE120001000000123456789",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("creditorAccountScheme is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                " ",
                "Vendor LLC",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("creditorAccountIdentification is required");

        assertThatThrownBy(() -> new PaymentInitiation(
                "INSTR-001",
                "E2E-001",
                "ACC-DEBTOR-001",
                new BigDecimal("100.00"),
                "AED",
                "IBAN",
                "AE120001000000123456789",
                " ",
                null
        )).isInstanceOf(IllegalArgumentException.class).hasMessage("creditorName is required");
    }
}
