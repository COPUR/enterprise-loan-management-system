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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class CustomerOutboxKafkaRelay {

    private static final Logger log = LoggerFactory.getLogger(CustomerOutboxKafkaRelay.class);

    private final JdbcTemplate jdbcTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final Set<UUID> dispatchedIds = ConcurrentHashMap.newKeySet();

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
        List<Map<String, Object>> pending = jdbcTemplate.queryForList("""
            SELECT o.id, o.aggregate_id, o.event_type, o.topic_name, o.payload::text AS payload_text
            FROM customer_service.event_outbox o
            ORDER BY o.created_at ASC
            LIMIT 50
            """);

        for (Map<String, Object> row : pending) {
            UUID eventId = (UUID) row.get("id");
            if (dispatchedIds.contains(eventId)) {
                continue;
            }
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
                dispatchedIds.add(eventId);
            } catch (Exception ex) {
                log.warn("Failed dispatching customer outbox event {} to topic {}: {}",
                    eventId, topicName, ex.getMessage());
            }
        }
    }
}
