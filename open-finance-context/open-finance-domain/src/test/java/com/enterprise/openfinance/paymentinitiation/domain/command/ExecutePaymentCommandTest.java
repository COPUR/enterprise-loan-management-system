package com.enterprise.openfinance.paymentinitiation.domain.command;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class ExecutePaymentCommandTest {

    @Test
    void shouldNormalizeExecutionCommand() {
        ExecutePaymentCommand command = new ExecutePaymentCommand(
                " PAY-1 ", new BigDecimal("100.00"), " aed ", Instant.parse("2026-08-02T10:00:00Z")
        );

        assertThat(command.paymentId()).isEqualTo("PAY-1");
        assertThat(command.amount()).isEqualByComparingTo("100");
        assertThat(command.currency()).isEqualTo("AED");
    }

    @Test
    void shouldRejectIncompleteExecutionCommands() {
        Instant now = Instant.parse("2026-08-02T10:00:00Z");

        assertThatThrownBy(() -> new ExecutePaymentCommand(" ", BigDecimal.ONE, "AED", now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExecutePaymentCommand("PAY-1", BigDecimal.ZERO, "AED", now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExecutePaymentCommand("PAY-1", BigDecimal.ONE, " ", now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ExecutePaymentCommand("PAY-1", BigDecimal.ONE, "AED", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
