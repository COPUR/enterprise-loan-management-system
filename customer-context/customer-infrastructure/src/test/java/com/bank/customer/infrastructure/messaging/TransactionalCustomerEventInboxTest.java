package com.bank.customer.infrastructure.messaging;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TransactionalCustomerEventInboxTest {

    @Test
    void shouldRunClaimedEventAndIgnoreDuplicate() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1, 0);
        TransactionalCustomerEventInbox inbox = new TransactionalCustomerEventInbox(jdbc);
        AtomicBoolean handled = new AtomicBoolean();

        assertThat(inbox.executeOnce(UUID.randomUUID(), "customer-credit-v1", () -> handled.set(true))).isTrue();
        assertThat(handled).isTrue();
        handled.set(false);
        assertThat(inbox.executeOnce(UUID.randomUUID(), "customer-credit-v1", () -> handled.set(true))).isFalse();
        assertThat(handled).isFalse();
    }

    @Test
    void shouldPropagateHandlerFailureSoTransactionAndKafkaOffsetCanRetry() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        TransactionalCustomerEventInbox inbox = new TransactionalCustomerEventInbox(jdbc);

        assertThatThrownBy(() -> inbox.executeOnce(UUID.randomUUID(), "customer-credit-v1", () -> {
            throw new IllegalStateException("domain failure");
        })).isInstanceOf(IllegalStateException.class).hasMessage("domain failure");
    }
}
