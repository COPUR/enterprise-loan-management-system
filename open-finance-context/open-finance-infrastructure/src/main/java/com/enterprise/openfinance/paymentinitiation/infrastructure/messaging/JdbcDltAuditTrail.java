package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.infrastructure.config.ConditionalOnDurablePersistence;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
@ConditionalOnDurablePersistence
public class JdbcDltAuditTrail {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public JdbcDltAuditTrail(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Inserts the first row of an (event_id, consumer_group). When the row already exists, its stored
     * original coordinates decide: identical coordinates are a redelivery of the same DLT record,
     * other coordinates are a replayed command that dead-lettered again (a new arrival that the
     * caller counts and logs, although no row is added).
     */
    @Transactional
    public DltAuditOutcome record(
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
        if (inserted == 1) {
            return DltAuditOutcome.RECORDED;
        }
        List<OriginalCoordinates> stored = jdbc.query("""
                        SELECT original_topic, original_partition, original_offset
                        FROM open_finance.event_dlt_audit
                        WHERE event_id = ? AND consumer_group = ?
                        """,
                (row, rowNumber) -> new OriginalCoordinates(
                        row.getString("original_topic"),
                        row.getObject("original_partition", Integer.class),
                        row.getObject("original_offset", Long.class)
                ),
                eventId,
                consumerGroup
        );
        OriginalCoordinates incoming = new OriginalCoordinates(originalTopic, originalPartition, originalOffset);
        // A row the conflict saw but this read cannot is counted as new: over-paging is the safe side.
        return !stored.isEmpty() && stored.getFirst().equals(incoming)
                ? DltAuditOutcome.REDELIVERED
                : DltAuditOutcome.REPEAT_ARRIVAL;
    }

    private record OriginalCoordinates(String topic, Integer partition, Long offset) {
    }
}
