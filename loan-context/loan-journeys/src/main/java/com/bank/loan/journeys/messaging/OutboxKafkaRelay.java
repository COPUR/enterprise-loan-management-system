package com.bank.loan.journeys.messaging;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class OutboxKafkaRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxKafkaRelay.class);
    private static final int MAX_RETRY_ATTEMPTS = 3;

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public OutboxKafkaRelay(
            JdbcTemplate jdbcTemplate,
            KafkaTemplate<String, String> kafkaTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${lend.journeys.outbox.poll-ms:150}")
    @Transactional
    public void relayPendingEvents() {
        List<Map<String, Object>> pending = jdbcTemplate.queryForList("""
            SELECT o.id, o.aggregate_id, o.topic_name, o.payload::text AS payload_text,
                   o.correlation_id, o.traceparent, o.retry_count
            FROM loan_service.event_outbox o
            LEFT JOIN loan_service.outbox_dispatches d ON d.event_id = o.id
            WHERE d.event_id IS NULL
              AND o.dead_lettered_at IS NULL
            ORDER BY o.created_at ASC
            LIMIT 50
            FOR UPDATE OF o SKIP LOCKED
            """);

        for (Map<String, Object> row : pending) {
            UUID eventId = (UUID) row.get("id");
            String aggregateId = (String) row.get("aggregate_id");
            String topicName = (String) row.get("topic_name");
            String payloadText = (String) row.get("payload_text");
            String correlationId = (String) row.get("correlation_id");
            String traceparent = (String) row.get("traceparent");
            try {
                ProducerRecord<String, String> record = new ProducerRecord<>(topicName, aggregateId, payloadText);
                if (correlationId != null && !correlationId.isBlank()) {
                    record.headers().add("correlation_id", correlationId.getBytes(StandardCharsets.UTF_8));
                }
                if (traceparent != null && !traceparent.isBlank()) {
                    record.headers().add("traceparent", traceparent.getBytes(StandardCharsets.UTF_8));
                }
                kafkaTemplate.send(record).get();
                jdbcTemplate.update("""
                    INSERT INTO loan_service.outbox_dispatches (event_id, topic_name)
                    VALUES (?, ?)
                    ON CONFLICT (event_id) DO NOTHING
                    """, eventId, topicName);
            } catch (Exception ex) {
                log.warn("Failed dispatching loan outbox event {} to topic {}: {}",
                    eventId, topicName, ex.getMessage());
                jdbcTemplate.update("""
                    UPDATE loan_service.event_outbox
                    SET retry_count = retry_count + 1,
                        last_error = ?,
                        dead_lettered_at = CASE WHEN retry_count + 1 >= ? THEN CURRENT_TIMESTAMP ELSE NULL END
                    WHERE id = ?
                    """, ex.getMessage(), MAX_RETRY_ATTEMPTS, eventId);
            }
        }
    }
}
