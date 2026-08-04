package com.bank.customer.infrastructure.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Component
class TransactionalCustomerEventInbox {

    private final JdbcTemplate jdbc;

    TransactionalCustomerEventInbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    boolean executeOnce(UUID eventId, String consumerGroup, Runnable handler) {
        int claimed = jdbc.update("""
            INSERT INTO customer_service.event_inbox (event_id, consumer_group, received_at)
            VALUES (?, ?, ?)
            ON CONFLICT (event_id, consumer_group) DO NOTHING
            """, eventId, consumerGroup, Timestamp.from(Instant.now()));
        if (claimed == 0) {
            return false;
        }
        handler.run();
        return true;
    }
}
