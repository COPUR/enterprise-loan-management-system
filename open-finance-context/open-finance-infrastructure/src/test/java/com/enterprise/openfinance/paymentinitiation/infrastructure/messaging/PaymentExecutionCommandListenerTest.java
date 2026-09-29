package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentNotExecutableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.serializer.DeserializationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class PaymentExecutionCommandListenerTest {

    private static final String GROUP = "payment-worker";

    @Test
    void shouldExecuteFirstCommandInsideInboxBoundary() {
        IdempotentKafkaMessageExecutor messages = mock(IdempotentKafkaMessageExecutor.class);
        PaymentExecutionUseCase useCase = mock(PaymentExecutionUseCase.class);
        PaymentExecutionCommandMessage command = command();
        when(messages.execute(eq(command.eventId().toString()), eq(GROUP), any()))
                .thenAnswer(invocation -> {
                    invocation.getArgument(2, Runnable.class).run();
                    return true;
                });
        OpenFinanceEventingMetrics metrics = mock(OpenFinanceEventingMetrics.class);
        PaymentExecutionCommandListener listener = new PaymentExecutionCommandListener(
                messages, useCase, metrics, GROUP
        );

        listener.consume(command, command.paymentId());

        verify(useCase).execute(new ExecutePaymentCommand(
                command.paymentId(), command.amount(), command.currency(), command.requestedAt()
        ));
        verify(metrics).recordOutcome("processed");
    }

    @Test
    void shouldAcknowledgeDuplicateWithoutExecutingBusinessEffect() {
        IdempotentKafkaMessageExecutor messages = mock(IdempotentKafkaMessageExecutor.class);
        PaymentExecutionUseCase useCase = mock(PaymentExecutionUseCase.class);
        PaymentExecutionCommandMessage command = command();
        when(messages.execute(eq(command.eventId().toString()), eq(GROUP), any())).thenReturn(false);
        OpenFinanceEventingMetrics metrics = mock(OpenFinanceEventingMetrics.class);
        PaymentExecutionCommandListener listener = new PaymentExecutionCommandListener(
                messages, useCase, metrics, GROUP
        );

        listener.consume(command, command.paymentId());

        verify(useCase, never()).execute(any());
        verify(metrics).recordOutcome("duplicate");
    }

    @Test
    void shouldRejectMismatchedKafkaKey() {
        OpenFinanceEventingMetrics metrics = mock(OpenFinanceEventingMetrics.class);
        PaymentExecutionUseCase useCase = mock(PaymentExecutionUseCase.class);
        PaymentExecutionCommandListener listener = new PaymentExecutionCommandListener(
                mock(IdempotentKafkaMessageExecutor.class), useCase, metrics, GROUP
        );
        PaymentExecutionCommandMessage command = command();

        assertThatThrownBy(() -> listener.consume(command, "OTHER-PAYMENT"))
                .isInstanceOf(PaymentExecutionContractException.class);
        verify(useCase, never()).execute(any());
        verify(metrics).recordOutcome("failed");
    }

    @Test
    void shouldLeaveDeadLettersToTheByteLevelAuditListener() throws Exception {
        RetryableTopic policy = PaymentExecutionCommandListener.class
                .getDeclaredMethod("consume", PaymentExecutionCommandMessage.class, String.class)
                .getAnnotation(RetryableTopic.class);

        assertThat(policy.autoStartDltHandler())
                .as("the framework DLT container would re-run the JSON deserializer on poison bytes")
                .isEqualTo("false");
        assertThat(Arrays.stream(PaymentExecutionCommandListener.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(DltHandler.class)))
                .isEmpty();
    }

    @Test
    void shouldRetryTwiceAndSendContractOrDeserializationFailuresDirectlyToDlt() throws Exception {
        RetryableTopic policy = PaymentExecutionCommandListener.class
                .getDeclaredMethod("consume", PaymentExecutionCommandMessage.class, String.class)
                .getAnnotation(RetryableTopic.class);

        assertThat(policy.attempts()).isEqualTo("3");
        assertThat(policy.exclude()).contains(
                PaymentExecutionContractException.class,
                DeserializationException.class
        );
    }

    /** HLD 14.1: a business rejection gets an explicit outcome (the DLT audit row), never a timed retry. */
    @Test
    void shouldSendNonExecutablePaymentsDirectlyToDlt() throws Exception {
        RetryableTopic policy = PaymentExecutionCommandListener.class
                .getDeclaredMethod("consume", PaymentExecutionCommandMessage.class, String.class)
                .getAnnotation(RetryableTopic.class);

        assertThat(policy.exclude()).contains(PaymentNotExecutableException.class);
        assertThat(policy.traversingCauses())
                .as("the listener failure arrives wrapped in ListenerExecutionFailedException")
                .isEqualTo("true");
    }

    private static PaymentExecutionCommandMessage command() {
        return new PaymentExecutionCommandMessage(
                UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15"),
                "PAY-1",
                new BigDecimal("100.00"),
                "AED",
                Instant.parse("2026-08-02T10:00:00Z"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );
    }
}
