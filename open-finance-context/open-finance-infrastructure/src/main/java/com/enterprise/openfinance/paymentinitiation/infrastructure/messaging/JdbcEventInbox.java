package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Repository
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class JdbcEventInbox {

    private final JdbcTemplate jdbc;

    public JdbcEventInbox(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean claim(String eventId, String consumerGroup, Instant receivedAt) {
        try {
            int inserted = jdbc.update("""
                    INSERT INTO open_finance.event_inbox (event_id, consumer_group, received_at)
                    VALUES (?, ?, ?)
                    ON CONFLICT (event_id, consumer_group) DO NOTHING
                    """,
                    UUID.fromString(eventId),
                    consumerGroup,
                    Timestamp.from(receivedAt)
            );
            return inserted == 1;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }
}
