package com.bank.loan.journeys.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class OutboxKafkaRelay {

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    public OutboxKafkaRelay(
            JdbcTemplate jdbcTemplate,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${lend.journeys.outbox.poll-ms:150}")
    public void relayPendingEvents() {
        dispatchFromTable("loan_service.event_outbox", false);
        dispatchFromTable("customer_service.event_outbox", true);
    }

    private void dispatchFromTable(String tableName, boolean envelopePayload) {
        List<Map<String, Object>> pending = jdbcTemplate.queryForList("""
            SELECT o.id, o.aggregate_id, o.event_type, o.topic_name, o.payload::text AS payload_text
            FROM %s o
            LEFT JOIN loan_service.outbox_dispatches d ON d.event_id = o.id
            WHERE d.event_id IS NULL
            ORDER BY o.created_at ASC
            LIMIT 50
            """.formatted(tableName));

        for (Map<String, Object> row : pending) {
            UUID eventId = (UUID) row.get("id");
            String aggregateId = (String) row.get("aggregate_id");
            String topicName = (String) row.get("topic_name");
            String payloadText = (String) row.get("payload_text");
            String message = envelopePayload
                ? wrapEnvelope(eventId, (String) row.get("event_type"), payloadText)
                : payloadText;
            try {
                kafkaTemplate.send(topicName, aggregateId, message).get();
                jdbcTemplate.update("""
                    INSERT INTO loan_service.outbox_dispatches (event_id, topic_name)
                    VALUES (?, ?)
                    ON CONFLICT (event_id) DO NOTHING
                    """, eventId, topicName);
            } catch (Exception ex) {
                return;
            }
        }
    }

    private String wrapEnvelope(UUID eventId, String eventType, String payloadJson) {
        try {
            Object parsedPayload = objectMapper.readTree(payloadJson);
            return objectMapper.writeValueAsString(Map.of(
                "eventId", eventId.toString(),
                "eventType", eventType,
                "payload", parsedPayload
            ));
        } catch (Exception ex) {
            return payloadJson;
        }
    }
}
