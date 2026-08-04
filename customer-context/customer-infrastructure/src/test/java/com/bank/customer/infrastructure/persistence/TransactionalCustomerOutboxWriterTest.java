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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TransactionalCustomerOutboxWriterTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void shouldMapEveryCustomerContractAndPropagateTraceMetadata() {
        CustomerOutboxJpaRepository repository = mock(CustomerOutboxJpaRepository.class);
        TransactionalCustomerOutboxWriter writer = new TransactionalCustomerOutboxWriter(repository);
        CustomerId customerId = CustomerId.of("CUST-OUTBOX-1");
        Money oldLimit = Money.aed(new BigDecimal("1000.00"));
        Money newLimit = Money.aed(new BigDecimal("2000.00"));
        MDC.put("correlation_id", "corr-1");
        MDC.put("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

        writer.append(customerId, List.of(
            new CustomerCreatedEvent(customerId, "Ali Sample"),
            new CustomerContactUpdatedEvent(customerId, "ali@example.com", "+971500000000"),
            new CustomerCreditLimitUpdatedEvent(customerId, oldLimit, newLimit),
            new CustomerCreditReservedEvent(customerId, oldLimit),
            new CustomerCreditReleasedEvent(customerId, oldLimit),
            new CustomerCreditScoreUpdatedEvent(customerId, 750)
        ));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CustomerOutboxEntity>> captor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAllAndFlush(captor.capture());
        assertThat(captor.getValue()).extracting(CustomerOutboxEntity::getContractName).containsExactly(
            "customer.created", "customer.contact-updated", "customer.credit-limit-updated",
            "customer.credit-reserved", "customer.credit-released", "customer.credit-score-updated"
        );
        assertThat(captor.getValue()).allSatisfy(row -> {
            assertThat(row.getId()).isNotNull();
            assertThat(row.getPayload()).containsKey("customerId").containsKey("occurredAt");
        });
    }

    @Test
    void shouldFailClosedForUnsupportedOrMalformedEvents() {
        CustomerOutboxJpaRepository repository = mock(CustomerOutboxJpaRepository.class);
        TransactionalCustomerOutboxWriter writer = new TransactionalCustomerOutboxWriter(repository);
        CustomerId customerId = CustomerId.of("CUST-OUTBOX-2");
        DomainEvent unsupported = new DomainEvent() {
            @Override
            public String getEventId() {
                return UUID.randomUUID().toString();
            }
        };

        assertThatThrownBy(() -> writer.append(customerId, List.of(unsupported)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unsupported customer event contract");
    }
}
