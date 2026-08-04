package com.bank.customer.infrastructure.messaging;

import com.bank.customer.application.saga.CustomerCreditSaga;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CustomerCrossContextEventConsumerTest {

    @Test
    void shouldConsumeVersionedCrossContextContractsThroughInbox() {
        TransactionalCustomerEventInbox inbox = mock(TransactionalCustomerEventInbox.class);
        CustomerCreditSaga saga = mock(CustomerCreditSaga.class);
        doAnswer(invocation -> {
            invocation.getArgument(2, Runnable.class).run();
            return true;
        }).when(inbox).executeOnce(any(), eq("customer-credit-v1"), any());
        CustomerCrossContextEventConsumer consumer = new CustomerCrossContextEventConsumer(
            new ObjectMapper(), inbox, saga, "customer-credit-v1"
        );

        consumer.onLoanDisbursed(record("""
            {"payload":{"loanId":"LOAN-1","customerId":"CUST-1","principalAmount":{"amount":125.50,"currency":"AED"},"disbursementDate":"2026-08-03"}}
            """));
        consumer.onLoanFullyPaid(record("""
            {"loanId":"LOAN-1","customerId":"CUST-1"}
            """));
        consumer.onPaymentFailed(record("""
            {"paymentId":"PAY-1","customerId":"CUST-1","failureReason":"rejected"}
            """));

        verify(saga).handleLoanDisbursed(any());
        verify(saga).handleLoanFullyPaid(any());
        verify(saga).handlePaymentFailed(any());
    }

    @Test
    void shouldRejectMalformedOrUnidentifiedMessages() {
        CustomerCrossContextEventConsumer consumer = new CustomerCrossContextEventConsumer(
            new ObjectMapper(), mock(TransactionalCustomerEventInbox.class), mock(CustomerCreditSaga.class),
            "customer-credit-v1"
        );

        assertThatThrownBy(() -> consumer.onLoanDisbursed(new ConsumerRecord<>("topic", 0, 0, null, "not-json")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Invalid customer event contract");
        assertThatThrownBy(() -> consumer.onLoanFullyPaid(new ConsumerRecord<>("topic", 0, 0, null, "{}")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("UUID event_id");
    }

    private static ConsumerRecord<String, String> record(String body) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>("topic", 0, 0, null, body);
        record.headers().add("event_id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
