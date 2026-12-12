package com.bank.loan.journeys.external;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class CustomerOutboxKafkaRelay {

    private static final Logger log = LoggerFactory.getLogger(CustomerOutboxKafkaRelay.class);
    private static final int BATCH_SIZE = 50;
    private static final int MAX_BATCHES_PER_POLL = 20;

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public CustomerOutboxKafkaRelay(
            JdbcTemplate jdbcTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${lend.journeys.outbox.poll-ms:150}")
    public void relayCustomerOutboxEvents() {
        Object lastCreatedAt = null;
        UUID lastEventId = null;

        for (int batch = 0; batch < MAX_BATCHES_PER_POLL; batch++) {
            List<Map<String, Object>> pending = fetchNextBatch(lastCreatedAt, lastEventId);
            if (pending.isEmpty()) {
                break;
            }

            for (Map<String, Object> row : pending) {
                UUID eventId = (UUID) row.get("id");
                lastCreatedAt = row.get("created_at");
                lastEventId = eventId;

                String aggregateId = (String) row.get("aggregate_id");
                String eventType = (String) row.get("event_type");
                String topicName = (String) row.get("topic_name");
                String payloadText = (String) row.get("payload_text");
                try {
                    Object parsedPayload = objectMapper.readTree(payloadText);
                    String envelope = objectMapper.writeValueAsString(Map.of(
                        "eventId", eventId.toString(),
                        "eventType", eventType,
                        "payload", parsedPayload
                    ));
                    kafkaTemplate.send(topicName, aggregateId, envelope).get();
                    jdbcTemplate.update("""
                        INSERT INTO loan_service.outbox_dispatches (event_id, topic_name)
                        VALUES (?, ?)
                        ON CONFLICT (event_id) DO NOTHING
                        """, eventId, topicName);
                } catch (Exception ex) {
                    log.warn("Failed dispatching customer outbox event {} to topic {}: {}",
                        eventId, topicName, ex.getMessage());
                }
            }

            if (pending.size() < BATCH_SIZE) {
                break;
            }
        }
    }

    private List<Map<String, Object>> fetchNextBatch(Object lastCreatedAt, UUID lastEventId) {
        if (lastCreatedAt == null || lastEventId == null) {
            return jdbcTemplate.queryForList("""
                SELECT o.id, o.aggregate_id, o.event_type, o.topic_name, o.payload::text AS payload_text, o.created_at
                FROM customer_service.event_outbox o
                LEFT JOIN loan_service.outbox_dispatches d ON d.event_id = o.id
                WHERE d.event_id IS NULL
                ORDER BY o.created_at ASC, o.id ASC
                LIMIT ?
                """, BATCH_SIZE);
        }
        return jdbcTemplate.queryForList("""
            SELECT o.id, o.aggregate_id, o.event_type, o.topic_name, o.payload::text AS payload_text, o.created_at
            FROM customer_service.event_outbox o
            LEFT JOIN loan_service.outbox_dispatches d ON d.event_id = o.id
            WHERE d.event_id IS NULL
              AND (o.created_at > ? OR (o.created_at = ? AND o.id > ?))
            ORDER BY o.created_at ASC, o.id ASC
            LIMIT ?
            """, lastCreatedAt, lastCreatedAt, lastEventId, BATCH_SIZE);
    }
}
