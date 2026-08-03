package com.enterprise.openfinance.paymentinitiation.domain.exception;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class PaymentExecutionContractExceptionTest {

    @Test
    void shouldPreserveContractFailureMessage() {
        PaymentExecutionContractException exception =
                new PaymentExecutionContractException("Kafka key must match paymentId");

        assertThat(exception).hasMessage("Kafka key must match paymentId");
    }
}
