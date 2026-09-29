package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class PaymentExecutionDltAuditListenerTest {

    private static final String MAIN_GROUP = "open-finance-payment-execution-v1";
    private static final String TOPIC = "openfinance.command.payment-execution.v1";
    private static final String DLT = TOPIC + ".dlt";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final String DESERIALIZATION_EXCEPTION =
            "org.springframework.kafka.support.serializer.DeserializationException";
    private static final UUID EVENT_ID = UUID.fromString("87396a5c-3acf-41bf-a82c-c5b01a3f7d15");

    private static final Logger LISTENER_LOGGER =
            (Logger) LoggerFactory.getLogger(PaymentExecutionDltAuditListener.class);

    private final JdbcDltAuditTrail auditTrail = mock(JdbcDltAuditTrail.class);
    private ListAppender<ILoggingEvent> capturedLogs;
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PaymentExecutionDltAuditListener listener = new PaymentExecutionDltAuditListener(
            auditTrail, new OpenFinanceEventingMetrics(registry, Clock.systemUTC()), MAIN_GROUP
    );

    @Test
    void shouldAuditMalformedBytesUnderADeterministicSurrogateOfTheOriginalCoordinates() {
        recordsSucceed();
        RecordHeaders headers = originalCoordinates(3, 42L);
        headers.add(KafkaHeaders.EXCEPTION_FQCN, utf8(DESERIALIZATION_EXCEPTION));

        listener.audit(dltRecord("{not-json".getBytes(StandardCharsets.UTF_8), headers));

        verify(auditTrail).record(
                UUID.nameUUIDFromBytes(("dlt:" + TOPIC + ":3:42").getBytes(StandardCharsets.UTF_8)),
                MAIN_GROUP, TOPIC, 3, 42L, DESERIALIZATION_EXCEPTION, null
        );
        assertThat(dltCount()).isEqualTo(1.0);
    }

    @Test
    void shouldPreferTheStableIdHeaderWrittenByTheOutboxRouter() {
        recordsSucceed();
        RecordHeaders headers = originalCoordinates(0, 7L);
        headers.add("id", utf8("\"" + EVENT_ID + "\""));
        headers.add("traceparent", utf8(TRACEPARENT));

        listener.audit(dltRecord("{not-json".getBytes(StandardCharsets.UTF_8), headers));

        verify(auditTrail).record(EVENT_ID, MAIN_GROUP, TOPIC, 0, 7L, null, TRACEPARENT);
    }

    @Test
    void shouldFallBackToTheJsonEventIdAndTraceparentWhenHeadersCarryNeither() {
        recordsSucceed();
        RecordHeaders headers = originalCoordinates(1, 9L);
        headers.add("traceparent", utf8("not-a-traceparent"));
        byte[] payload = """
                {"eventId":"%s","paymentId":"PAY-1","traceparent":"%s"}
                """.formatted(EVENT_ID, TRACEPARENT).getBytes(StandardCharsets.UTF_8);

        listener.audit(dltRecord(payload, headers));

        verify(auditTrail).record(EVENT_ID, MAIN_GROUP, TOPIC, 1, 9L, null, TRACEPARENT);
    }

    @Test
    void shouldRecordTheCauseWhenTheListenerWrappedTheFailure() {
        recordsSucceed();
        RecordHeaders headers = originalCoordinates(0, 1L);
        headers.add(KafkaHeaders.EXCEPTION_FQCN,
                utf8("org.springframework.kafka.listener.ListenerExecutionFailedException"));
        headers.add(KafkaHeaders.EXCEPTION_CAUSE_FQCN, utf8(IllegalStateException.class.getName()));

        listener.audit(dltRecord(null, headers));

        verify(auditTrail).record(any(UUID.class), anyString(), anyString(), anyInt(), anyLong(),
                eq(IllegalStateException.class.getName()), isNull());
    }

    @Test
    void shouldDropAnExceptionTypeThatIsNotAJavaClassName() {
        recordsSucceed();
        RecordHeaders headers = originalCoordinates(0, 1L);
        headers.add(KafkaHeaders.EXCEPTION_FQCN, utf8("psu.name@example.com failed; stack=..."));

        listener.audit(dltRecord(null, headers));

        verify(auditTrail).record(any(UUID.class), anyString(), anyString(), anyInt(), anyLong(),
                isNull(), isNull());
    }

    @Test
    void shouldUseTheDltRecordCoordinatesWhenNoOriginalHeadersArePresent() {
        recordsSucceed();

        listener.audit(dltRecord(new byte[] {0x00, 0x01}, new RecordHeaders()));

        verify(auditTrail).record(
                UUID.nameUUIDFromBytes(("dlt:" + DLT + ":2:5").getBytes(StandardCharsets.UTF_8)),
                MAIN_GROUP, null, null, null, null, null
        );
    }

    @Test
    void shouldReadThePlainRecovererHeaderNamesWhenTheRetryTopicNamesAreAbsent() {
        recordsSucceed();
        RecordHeaders headers = new RecordHeaders();
        headers.add(KafkaHeaders.DLT_ORIGINAL_TOPIC, utf8(TOPIC));
        headers.add(KafkaHeaders.DLT_ORIGINAL_PARTITION, ByteBuffer.allocate(4).putInt(4).array());
        headers.add(KafkaHeaders.DLT_ORIGINAL_OFFSET, ByteBuffer.allocate(8).putLong(11L).array());
        headers.add(KafkaHeaders.DLT_EXCEPTION_FQCN, utf8(DESERIALIZATION_EXCEPTION));

        listener.audit(dltRecord(null, headers));

        verify(auditTrail).record(
                UUID.nameUUIDFromBytes(("dlt:" + TOPIC + ":4:11").getBytes(StandardCharsets.UTF_8)),
                MAIN_GROUP, TOPIC, 4, 11L, DESERIALIZATION_EXCEPTION, null
        );
    }

    @Test
    void shouldCountARedeliveredDeadLetterOnce() {
        when(auditTrail.record(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(DltAuditOutcome.RECORDED, DltAuditOutcome.REDELIVERED);
        ListAppender<ILoggingEvent> logs = captureLogs();
        RecordHeaders headers = originalCoordinates(3, 42L);
        ConsumerRecord<String, byte[]> redelivered = dltRecord("{not-json".getBytes(StandardCharsets.UTF_8), headers);

        listener.audit(redelivered);
        listener.audit(redelivered);

        UUID surrogate = UUID.nameUUIDFromBytes(("dlt:" + TOPIC + ":3:42").getBytes(StandardCharsets.UTF_8));
        verify(auditTrail, times(2)).record(surrogate, MAIN_GROUP, TOPIC, 3, 42L, null, null);
        assertThat(dltCount()).isEqualTo(1.0);
        assertThat(errorLogs(logs)).hasSize(1);
    }

    /**
     * A replayed command keeps its event id (HLD 14.2) and can dead-letter again at a new offset: the
     * row for the key already exists, yet it is a new DLT arrival that must be counted and paged.
     */
    @Test
    void shouldCountAndLogARepeatArrivalOfTheSameEventAtNewCoordinates() {
        when(auditTrail.record(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(DltAuditOutcome.RECORDED, DltAuditOutcome.REPEAT_ARRIVAL);
        ListAppender<ILoggingEvent> logs = captureLogs();
        RecordHeaders first = originalCoordinates(0, 7L);
        first.add("id", utf8(EVENT_ID.toString()));
        RecordHeaders replayed = originalCoordinates(0, 19L);
        replayed.add("id", utf8(EVENT_ID.toString()));

        listener.audit(dltRecord(null, first));
        listener.audit(dltRecord(null, replayed));

        assertThat(dltCount()).isEqualTo(2.0);
        assertThat(errorLogs(logs)).hasSize(2);
        assertThat(errorLogs(logs).get(0).getKeyValuePairs())
                .anySatisfy(pair -> {
                    assertThat(pair.key).isEqualTo("repeat_arrival");
                    assertThat(pair.value).isEqualTo(false);
                });
        assertThat(errorLogs(logs).get(1).getKeyValuePairs())
                .anySatisfy(pair -> {
                    assertThat(pair.key).isEqualTo("repeat_arrival");
                    assertThat(pair.value).isEqualTo(true);
                });
    }

    @Test
    void shouldIgnoreCorruptCoordinateHeadersInsteadOfBlockingTheAuditConsumer() {
        recordsSucceed();
        RecordHeaders headers = new RecordHeaders();
        headers.add(KafkaHeaders.ORIGINAL_TOPIC, utf8("t".repeat(300)));
        headers.add(KafkaHeaders.ORIGINAL_PARTITION, ByteBuffer.allocate(4).putInt(-1).array());
        headers.add(KafkaHeaders.ORIGINAL_OFFSET, new byte[] {0x01});

        listener.audit(dltRecord(null, headers));

        verify(auditTrail).record(
                UUID.nameUUIDFromBytes(("dlt:" + DLT + ":2:5").getBytes(StandardCharsets.UTF_8)),
                MAIN_GROUP, "t".repeat(249), null, null, null, null
        );
    }

    private ListAppender<ILoggingEvent> captureLogs() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        LISTENER_LOGGER.addAppender(appender);
        capturedLogs = appender;
        return appender;
    }

    @AfterEach
    void detachLogCapture() {
        if (capturedLogs != null) {
            LISTENER_LOGGER.detachAppender(capturedLogs);
        }
    }

    private static List<ILoggingEvent> errorLogs(ListAppender<ILoggingEvent> logs) {
        return logs.list.stream().filter(event -> event.getLevel() == Level.ERROR).toList();
    }

    private void recordsSucceed() {
        when(auditTrail.record(any(), any(), any(), any(), any(), any(), any())).thenReturn(DltAuditOutcome.RECORDED);
    }

    private double dltCount() {
        return Optional.ofNullable(registry.find("open.finance.payment.execution.commands")
                        .tag("outcome", "dlt")
                        .counter())
                .map(Counter::count)
                .orElse(0.0);
    }

    private static RecordHeaders originalCoordinates(int partition, long offset) {
        RecordHeaders headers = new RecordHeaders();
        headers.add(KafkaHeaders.ORIGINAL_TOPIC, utf8(TOPIC));
        headers.add(KafkaHeaders.ORIGINAL_PARTITION, ByteBuffer.allocate(4).putInt(partition).array());
        headers.add(KafkaHeaders.ORIGINAL_OFFSET, ByteBuffer.allocate(8).putLong(offset).array());
        return headers;
    }

    private static ConsumerRecord<String, byte[]> dltRecord(byte[] value, RecordHeaders headers) {
        return new ConsumerRecord<>(
                DLT, 2, 5L, 0L, TimestampType.CREATE_TIME, 0, value == null ? 0 : value.length,
                "PAY-1", value, headers, Optional.empty()
        );
    }

    private static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
