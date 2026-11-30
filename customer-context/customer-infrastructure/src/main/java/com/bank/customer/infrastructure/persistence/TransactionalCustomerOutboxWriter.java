package com.bank.customer.infrastructure.persistence;

import com.bank.customer.domain.CustomerContactUpdatedEvent;
import com.bank.customer.domain.CustomerCreatedEvent;
import com.bank.customer.domain.CustomerCreditLimitUpdatedEvent;
import com.bank.customer.domain.CustomerCreditReleasedEvent;
import com.bank.customer.domain.CustomerCreditReservedEvent;
import com.bank.customer.domain.CustomerCreditScoreUpdatedEvent;
import com.bank.shared.kernel.domain.CustomerId;
import com.bank.shared.kernel.domain.DomainEvent;
import com.bank.shared.kernel.domain.Money;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class TransactionalCustomerOutboxWriter {

    private final CustomerOutboxJpaRepository repository;

    TransactionalCustomerOutboxWriter(CustomerOutboxJpaRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    void append(CustomerId customerId, List<DomainEvent> events) {
        List<CustomerOutboxEntity> rows = events.stream()
            .map(event -> toOutbox(customerId, event))
            .toList();
        repository.saveAllAndFlush(rows);
    }

    private static CustomerOutboxEntity toOutbox(CustomerId customerId, DomainEvent event) {
        UUID eventId = UUID.fromString(event.getEventId());
        String contractType = contractType(event);
        return new CustomerOutboxEntity(
            eventId,
            customerId.getValue(),
            event.getEventType(),
            "customer." + contractType,
            "evt.cus.customer." + contractType + ".v1",
            payload(event),
            valueOrDefault(MDC.get("correlation_id"), event.getEventId()),
            valueOrDefault(MDC.get("tenant_id"), "default"),
            MDC.get("causation_id"),
            MDC.get("traceparent"),
            event.getOccurredOn()
        );
    }

    private static String contractType(DomainEvent event) {
        return switch (event) {
            case CustomerCreatedEvent ignored -> "created";
            case CustomerContactUpdatedEvent ignored -> "contact-updated";
            case CustomerCreditLimitUpdatedEvent ignored -> "credit-limit-updated";
            case CustomerCreditReservedEvent ignored -> "credit-reserved";
            case CustomerCreditReleasedEvent ignored -> "credit-released";
            case CustomerCreditScoreUpdatedEvent ignored -> "credit-score-updated";
            default -> throw new IllegalArgumentException("Unsupported customer event contract: " + event.getEventType());
        };
    }

    private static Map<String, Object> payload(DomainEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        switch (event) {
            case CustomerCreatedEvent created -> {
                payload.put("customerId", created.getCustomerId().getValue());
                payload.put("customerName", created.getCustomerName());
            }
            case CustomerContactUpdatedEvent contact -> {
                payload.put("customerId", contact.getCustomerId().getValue());
                payload.put("email", contact.getNewEmail());
                payload.put("phoneNumber", contact.getNewPhoneNumber());
            }
            case CustomerCreditLimitUpdatedEvent limit -> {
                payload.put("customerId", limit.getCustomerId().getValue());
                payload.put("oldCreditLimit", money(limit.getOldCreditLimit()));
                payload.put("newCreditLimit", money(limit.getNewCreditLimit()));
            }
            case CustomerCreditReservedEvent reserved -> {
                payload.put("customerId", reserved.getCustomerId().getValue());
                payload.put("amount", money(reserved.getReservedAmount()));
            }
            case CustomerCreditReleasedEvent released -> {
                payload.put("customerId", released.getCustomerId().getValue());
                payload.put("amount", money(released.getReleasedAmount()));
            }
            case CustomerCreditScoreUpdatedEvent score -> {
                payload.put("customerId", score.getCustomerId().getValue());
                payload.put("creditScore", score.getNewCreditScore());
            }
            default -> throw new IllegalArgumentException("Unsupported customer event contract: " + event.getEventType());
        }
        payload.put("occurredAt", event.getOccurredOn().toString());
        return payload;
    }

    private static Map<String, Object> money(Money money) {
        return Map.of(
            "amount", money.getAmount(),
            "currency", money.getCurrency().getCurrencyCode()
        );
    }

    private static String valueOrDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
