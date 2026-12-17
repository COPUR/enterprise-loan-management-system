package com.bank.customer.infrastructure.messaging;

import com.bank.customer.application.saga.CustomerCreditSaga;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.Money;
import com.bank.shared.kernel.event.LoanDisbursedEvent;
import com.bank.shared.kernel.event.LoanFullyPaidEvent;
import com.bank.shared.kernel.event.PaymentFailedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Currency;
import java.util.UUID;

@Component
class CustomerCrossContextEventConsumer {

    private final ObjectMapper objectMapper;
    private final TransactionalCustomerEventInbox inbox;
    private final CustomerCreditSaga saga;
    private final String consumerGroup;

    CustomerCrossContextEventConsumer(
            ObjectMapper objectMapper,
            TransactionalCustomerEventInbox inbox,
            CustomerCreditSaga saga,
            @Value("${customer.messaging.consumer-group:customer-credit-v1}") String consumerGroup
    ) {
        this.objectMapper = objectMapper;
        this.inbox = inbox;
        this.saga = saga;
        this.consumerGroup = consumerGroup;
    }

    @KafkaListener(
        topics = "${customer.messaging.loan-disbursed-topic:evt.ln.loan.disbursed.v1}",
        groupId = "${customer.messaging.consumer-group:customer-credit-v1}"
    )
    void onLoanDisbursed(ConsumerRecord<String, String> record) {
        JsonNode payload = payload(record);
        UUID eventId = eventId(record, payload);
        inbox.executeOnce(eventId, consumerGroup, () -> saga.handleLoanDisbursed(new LoanDisbursedEvent(
            requiredText(payload, "loanId"),
            CustomerId.of(requiredText(payload, "customerId")),
            money(payload.path("principalAmount")),
            LocalDate.parse(requiredText(payload, "disbursementDate"))
        )));
    }

    @KafkaListener(
        topics = "${customer.messaging.loan-fully-paid-topic:evt.ln.loan.fully-paid.v1}",
        groupId = "${customer.messaging.consumer-group:customer-credit-v1}"
    )
    void onLoanFullyPaid(ConsumerRecord<String, String> record) {
        JsonNode payload = payload(record);
        UUID eventId = eventId(record, payload);
        Money releasedAmount = payload.hasNonNull("releasedAmount")
            ? money(payload.path("releasedAmount"))
            : null;
        inbox.executeOnce(eventId, consumerGroup, () -> saga.handleLoanFullyPaid(new LoanFullyPaidEvent(
            requiredText(payload, "loanId"),
            CustomerId.of(requiredText(payload, "customerId")),
            releasedAmount
        )));
    }

    @KafkaListener(
        topics = "${customer.messaging.payment-failed-topic:evt.pay.payment.failed.v1}",
        groupId = "${customer.messaging.consumer-group:customer-credit-v1}"
    )
    void onPaymentFailed(ConsumerRecord<String, String> record) {
        JsonNode payload = payload(record);
        UUID eventId = eventId(record, payload);
        inbox.executeOnce(eventId, consumerGroup, () -> saga.handlePaymentFailed(new PaymentFailedEvent(
            requiredText(payload, "paymentId"),
            CustomerId.of(requiredText(payload, "customerId")),
            requiredText(payload, "failureReason")
        )));
    }

    private JsonNode payload(ConsumerRecord<String, String> record) {
        try {
            JsonNode root = objectMapper.readTree(record.value());
            JsonNode payload = root.path("payload");
            return payload.isObject() ? payload : root;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid customer event contract", exception);
        }
    }

    private static UUID eventId(ConsumerRecord<String, String> record, JsonNode payload) {
        Header header = firstHeader(record, "event_id", "eventId", "id", "idempotencyKey");
        String raw = header == null ? payload.path("eventId").asText(record.key())
            : new String(header.value(), StandardCharsets.UTF_8);
        try {
            return UUID.fromString(raw);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Customer event requires a UUID event_id", exception);
        }
    }

    private static Header firstHeader(ConsumerRecord<String, String> record, String... names) {
        for (String name : names) {
            Header header = record.headers().lastHeader(name);
            if (header != null) {
                return header;
            }
        }
        return null;
    }

    private static Money money(JsonNode node) {
        if (!node.isObject()) {
            throw new IllegalArgumentException("principalAmount must contain amount and currency");
        }
        if (!node.hasNonNull("amount") || !node.path("amount").isNumber()) {
            throw new IllegalArgumentException("principalAmount.amount must be numeric");
        }
        BigDecimal amount = node.path("amount").decimalValue();
        Currency currency = Currency.getInstance(requiredText(node, "currency"));
        return Money.of(amount, currency);
    }

    private static String requiredText(JsonNode node, String field) {
        String value = node.path(field).asText();
        if (value.isBlank()) {
            throw new IllegalArgumentException("Missing required event field: " + field);
        }
        return value;
    }
}
