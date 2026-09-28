package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Repository
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class JdbcDltAuditTrail {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public JdbcDltAuditTrail(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Returns true only for the first row of an (event_id, consumer_group), so a redelivered dead
     * letter is neither duplicated nor counted twice.
     */
    @Transactional
    public boolean record(
            UUID eventId,
            String consumerGroup,
            String originalTopic,
            Integer originalPartition,
            Long originalOffset,
            String exceptionType,
            String traceparent
    ) {
        Instant observedAt = Instant.now(clock);
        int inserted = jdbc.update("""
                        INSERT INTO open_finance.event_dlt_audit (
                            event_id, consumer_group, original_topic, original_partition,
                            original_offset, exception_type, traceparent, observed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (event_id, consumer_group) DO NOTHING
                        """,
                eventId,
                consumerGroup,
                originalTopic,
                originalPartition,
                originalOffset,
                exceptionType,
                traceparent,
                Timestamp.from(observedAt)
        );
        return inserted == 1;
    }
}
