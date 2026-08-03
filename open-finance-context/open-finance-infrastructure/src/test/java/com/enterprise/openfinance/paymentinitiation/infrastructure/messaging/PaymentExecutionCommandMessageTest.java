package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("unit")
class PaymentExecutionCommandMessageTest {

    private static final UUID EVENT_ID = UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15");
    private static final Instant REQUESTED_AT = Instant.parse("2026-08-02T10:00:00Z");

    @Test
    void shouldNormalizeAndMapExternalCommand() {
        PaymentExecutionCommandMessage message = new PaymentExecutionCommandMessage(
                EVENT_ID, " PAY-1 ", new BigDecimal("100.00"), " aed ", REQUESTED_AT, " trace-1 "
        );

        assertThat(message.paymentId()).isEqualTo("PAY-1");
        assertThat(message.amount()).isEqualByComparingTo("100");
        assertThat(message.currency()).isEqualTo("AED");
        assertThat(message.traceparent()).isEqualTo("trace-1");
        assertThat(message.toCommand().paymentId()).isEqualTo("PAY-1");
    }

    @Test
    void shouldRejectInvalidExternalCommands() {
        assertThatThrownBy(() -> message(null, "PAY-1", BigDecimal.ONE, "AED", REQUESTED_AT))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThatThrownBy(() -> message(EVENT_ID, " ", BigDecimal.ONE, "AED", REQUESTED_AT))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThatThrownBy(() -> message(EVENT_ID, "PAY-1", BigDecimal.ZERO, "AED", REQUESTED_AT))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThatThrownBy(() -> message(EVENT_ID, "PAY-1", BigDecimal.ONE, " ", REQUESTED_AT))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThatThrownBy(() -> message(EVENT_ID, "PAY-1", BigDecimal.ONE, "AED", null))
                .isInstanceOf(PaymentExecutionContractException.class);
        assertThat(message(EVENT_ID, "PAY-1", BigDecimal.ONE, "AED", REQUESTED_AT).traceparent()).isNull();
    }

    private static PaymentExecutionCommandMessage message(
            UUID eventId,
            String paymentId,
            BigDecimal amount,
            String currency,
            Instant requestedAt
    ) {
        return new PaymentExecutionCommandMessage(
                eventId, paymentId, amount, currency, requestedAt, " "
        );
    }
}
