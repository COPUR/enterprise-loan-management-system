package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentExecutionKafkaConfiguration;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventContextFilter;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.DependsOn;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Records one event_dlt_audit row per dead-lettered payment execution command. It reads the DLT as
 * raw bytes under its own consumer group, so a poison pill that failed the command deserializer can
 * never fail here. Only identifiers, transport coordinates, the exception class and traceparent
 * are kept; the payload is never stored or logged. Every new DLT arrival, including a replayed
 * command that dead-letters again under its original event id, is counted and logged at ERROR
 * (repeat_arrival=true for the latter); only a redelivery of the same DLT record is silent.
 */
@Component
@ConditionalOnProperty(
        prefix = "open-finance.kafka.payment-execution",
        name = "enabled",
        havingValue = "true"
)
@DependsOn(PaymentExecutionKafkaConfiguration.PERSISTENCE_GUARD)
public class PaymentExecutionDltAuditListener {

    static final String LISTENER_ID = "payment-execution-dlt-audit-listener";

    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentExecutionDltAuditListener.class);
    private static final String LISTENER_EXECUTION_FAILED =
            "org.springframework.kafka.listener.ListenerExecutionFailedException";
    private static final Pattern JAVA_CLASS_NAME =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*$");
    private static final int MAX_EXCEPTION_TYPE_LENGTH = 512;
    private static final int MAX_TOPIC_LENGTH = 249;
    private static final int MAX_PARSED_PAYLOAD_BYTES = 1024 * 1024;
    private static final ObjectMapper PAYLOAD_READER = new ObjectMapper();

    private final JdbcDltAuditTrail dltAuditTrail;
    private final OpenFinanceEventingMetrics metrics;
    private final String consumerGroup;

    /** consumerGroup is the failing main group, which is what event_dlt_audit.consumer_group records. */
    public PaymentExecutionDltAuditListener(
            JdbcDltAuditTrail dltAuditTrail,
            OpenFinanceEventingMetrics metrics,
            @Value("${open-finance.kafka.payment-execution.group-id:open-finance-payment-execution-v1}")
            String consumerGroup
    ) {
        this.dltAuditTrail = dltAuditTrail;
        this.metrics = metrics;
        this.consumerGroup = consumerGroup;
    }

    @KafkaListener(
            id = LISTENER_ID,
            topics = "${open-finance.kafka.payment-execution.topic:openfinance.command.payment-execution.v1}.dlt",
            groupId = "${open-finance.kafka.payment-execution.dlt-audit-group-id:open-finance-payment-execution-v1-dlt-audit}",
            containerFactory = "paymentExecutionDltAuditContainerFactory"
    )
    public void audit(ConsumerRecord<String, byte[]> record) {
        Headers headers = record.headers();
        String originalTopic = truncate(
                utf8(firstPresent(headers, KafkaHeaders.ORIGINAL_TOPIC, KafkaHeaders.DLT_ORIGINAL_TOPIC)),
                MAX_TOPIC_LENGTH
        );
        Integer originalPartition = partition(
                firstPresent(headers, KafkaHeaders.ORIGINAL_PARTITION, KafkaHeaders.DLT_ORIGINAL_PARTITION));
        Long originalOffset = offset(
                firstPresent(headers, KafkaHeaders.ORIGINAL_OFFSET, KafkaHeaders.DLT_ORIGINAL_OFFSET));
        JsonNode payload = readPayload(record.value());
        UUID eventId = eventId(record, headers, payload, originalTopic, originalPartition, originalOffset);
        String exceptionType = exceptionType(headers);

        DltAuditOutcome outcome = dltAuditTrail.record(
                eventId, consumerGroup, originalTopic, originalPartition, originalOffset,
                exceptionType, traceparent(headers, payload)
        );
        if (!outcome.isNewArrival()) {
            LOGGER.atDebug()
                    .addKeyValue("event_id", eventId)
                    .log("Dead-lettered payment execution command already audited");
            return;
        }
        metrics.recordOutcome("dlt");
        LOGGER.atError()
                .addKeyValue("event_id", eventId)
                .addKeyValue("repeat_arrival", outcome == DltAuditOutcome.REPEAT_ARRIVAL)
                .addKeyValue("kafka_original_topic", originalTopic)
                .addKeyValue("kafka_original_partition", originalPartition)
                .addKeyValue("kafka_original_offset", originalOffset)
                .addKeyValue("kafka_dlt_topic", record.topic())
                .addKeyValue("kafka_dlt_partition", record.partition())
                .addKeyValue("kafka_dlt_offset", record.offset())
                .addKeyValue("exception_type", exceptionType)
                .log("Payment execution command moved to DLT");
    }

    /**
     * The outbox 'id' header first, then the payload eventId, then a deterministic surrogate from
     * the original coordinates (or the DLT record's own), so a redelivery maps to the same row.
     */
    private static UUID eventId(
            ConsumerRecord<String, byte[]> record,
            Headers headers,
            JsonNode payload,
            String originalTopic,
            Integer originalPartition,
            Long originalOffset
    ) {
        UUID fromHeader = canonicalUuid(stripJsonQuotes(utf8(headers.lastHeader("id"))));
        if (fromHeader != null) {
            return fromHeader;
        }
        UUID fromPayload = payload == null ? null : canonicalUuid(payload.path("eventId").asText(null));
        if (fromPayload != null) {
            return fromPayload;
        }
        String coordinates = originalTopic != null && originalPartition != null && originalOffset != null
                ? originalTopic + ":" + originalPartition + ":" + originalOffset
                : record.topic() + ":" + record.partition() + ":" + record.offset();
        return UUID.nameUUIDFromBytes(("dlt:" + coordinates).getBytes(StandardCharsets.UTF_8));
    }

    /** A wrapped listener failure is recorded as its cause; anything not a Java class name is dropped. */
    private static String exceptionType(Headers headers) {
        String top = javaClassName(utf8(firstPresent(
                headers, KafkaHeaders.EXCEPTION_FQCN, KafkaHeaders.DLT_EXCEPTION_FQCN)));
        String cause = javaClassName(utf8(firstPresent(
                headers, KafkaHeaders.EXCEPTION_CAUSE_FQCN, KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN)));
        return LISTENER_EXECUTION_FAILED.equals(top) && cause != null ? cause : top;
    }

    private static String traceparent(Headers headers, JsonNode payload) {
        String fromHeader = utf8(headers.lastHeader("traceparent"));
        if (isTraceparent(fromHeader)) {
            return fromHeader;
        }
        String fromPayload = payload == null ? null : payload.path("traceparent").asText(null);
        return isTraceparent(fromPayload) ? fromPayload : null;
    }

    private static boolean isTraceparent(String value) {
        return value != null && OpenFinanceEventContextFilter.W3C_TRACEPARENT.matcher(value).matches();
    }

    /** Parsed only to find identifiers; malformed or oversized payloads simply yield none. */
    private static JsonNode readPayload(byte[] value) {
        if (value == null || value.length == 0 || value.length > MAX_PARSED_PAYLOAD_BYTES) {
            return null;
        }
        try {
            return PAYLOAD_READER.readTree(value);
        } catch (IOException | RuntimeException unreadable) {
            return null;
        }
    }

    /** The retry-topic recoverer writes kafka_original-*; a plain recoverer writes kafka_dlt-original-*. */
    private static Header firstPresent(Headers headers, String preferred, String fallback) {
        Header header = headers.lastHeader(preferred);
        return header != null ? header : headers.lastHeader(fallback);
    }

    private static Integer partition(Header header) {
        if (header == null || header.value() == null || header.value().length != Integer.BYTES) {
            return null;
        }
        int partition = ByteBuffer.wrap(header.value()).getInt();
        return partition >= 0 ? partition : null;
    }

    private static Long offset(Header header) {
        if (header == null || header.value() == null || header.value().length != Long.BYTES) {
            return null;
        }
        long offset = ByteBuffer.wrap(header.value()).getLong();
        return offset >= 0 ? offset : null;
    }

    private static String javaClassName(String value) {
        return value != null && value.length() <= MAX_EXCEPTION_TYPE_LENGTH
                && JAVA_CLASS_NAME.matcher(value).matches() ? value : null;
    }

    private static UUID canonicalUuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            UUID uuid = UUID.fromString(value);
            return uuid.toString().equalsIgnoreCase(value) ? uuid : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static String stripJsonQuotes(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")
                ? trimmed.substring(1, trimmed.length() - 1)
                : trimmed;
    }

    private static String utf8(Header header) {
        return header == null || header.value() == null
                ? null
                : new String(header.value(), StandardCharsets.UTF_8);
    }

    private static String truncate(String value, int maxLength) {
        return value == null || value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
