package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentNotExecutableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentExecutionKafkaConfiguration;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * Drives the real retry-topic topology and both listeners against an in-JVM KRaft broker (no
 * Docker): a poison pill must reach the restricted DLT without a retry loop, be audited exactly
 * once by the byte-level audit consumer, and carry no exception message or stack trace headers.
 */
@Tag("integration")
@SpringJUnitConfig(PaymentExecutionRetryRoutingIntegrationTest.RoutingConfiguration.class)
@EmbeddedKafka(
        partitions = 1,
        topics = {
                PaymentExecutionRetryRoutingIntegrationTest.MAIN,
                PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".retry.1m",
                PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".retry.15m",
                PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".dlt"
        },
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
@TestPropertySource(properties = {
        "open-finance.persistence.mode=jpa",
        "open-finance.kafka.payment-execution.enabled=true",
        "open-finance.kafka.payment-execution.group-id=" + PaymentExecutionRetryRoutingIntegrationTest.GROUP,
        "open-finance.kafka.payment-execution.concurrency=1",
        "open-finance.kafka.payment-execution.partitions=1"
})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PaymentExecutionRetryRoutingIntegrationTest {

    static final String MAIN = "openfinance.command.payment-execution.v1";
    static final String GROUP = "payment-execution-routing-it";
    private static final String TRACEPARENT = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
    private static final byte[] POISON = "{not-json".getBytes(StandardCharsets.UTF_8);
    private static final Duration DELIVERY = Duration.ofSeconds(30);

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private JdbcDltAuditTrail auditTrail;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private PaymentExecutionUseCase paymentExecution;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Test
    @Order(1)
    void poisonPillReachesDltAndIsAudited() throws Exception {
        UUID eventId = UUID.randomUUID();

        long offset = sendPoisonPill(eventId);

        verify(auditTrail, timeout(DELIVERY.toMillis())).record(
                eq(eventId), eq(GROUP), eq(MAIN), eq(0), eq(offset),
                eq(DeserializationException.class.getName()), eq(TRACEPARENT)
        );
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(dltCount()).isEqualTo(1.0));
        verify(auditTrail, after(2_000).times(1)).record(
                any(), anyString(), any(), any(), any(), any(), any()
        );
        assertThat(endOffset(MAIN + ".retry.1m"))
                .as("malformed bytes cannot become valid through time-based retry")
                .isZero();
        assertThat(endOffset(MAIN + ".retry.15m")).isZero();
    }

    @Test
    @Order(2)
    void dltHeadersCarryNoStacktraceOrMessage() throws Exception {
        UUID eventId = UUID.randomUUID();
        sendPoisonPill(eventId);

        ConsumerRecord<String, byte[]> deadLetter = awaitDeadLetter(eventId);

        Headers headers = deadLetter.headers();
        assertThat(deadLetter.value()).as("raw bytes are routed unchanged").isEqualTo(POISON);
        // The retry-topic recoverer writes the kafka_original-* / kafka_exception-* names.
        assertThat(utf8(headers, KafkaHeaders.EXCEPTION_FQCN)).isEqualTo(DeserializationException.class.getName());
        assertThat(utf8(headers, KafkaHeaders.ORIGINAL_TOPIC)).isEqualTo(MAIN);
        assertThat(utf8(headers, "id")).isEqualTo(eventId.toString());
        assertThat(utf8(headers, "traceparent")).isEqualTo(TRACEPARENT);
        for (String forbidden : List.of(
                KafkaHeaders.EXCEPTION_MESSAGE, KafkaHeaders.EXCEPTION_STACKTRACE,
                KafkaHeaders.DLT_EXCEPTION_MESSAGE, KafkaHeaders.DLT_EXCEPTION_STACKTRACE,
                KafkaHeaders.KEY_EXCEPTION_MESSAGE, KafkaHeaders.KEY_EXCEPTION_STACKTRACE,
                "springDeserializerExceptionValue")) {
            assertThat(headers.lastHeader(forbidden)).as(forbidden).isNull();
        }
    }

    /**
     * A pending or rejected payment cannot become executable by waiting (HLD 14.1): the command goes
     * straight to the DLT, whose audit row is the persisted rejection outcome, and never to a retry tier.
     */
    @Test
    @Order(3)
    void nonExecutablePaymentSkipsRetryTopics() throws Exception {
        UUID eventId = UUID.randomUUID();
        when(paymentExecution.execute(any()))
                .thenThrow(new PaymentNotExecutableException("Payment is not ready for execution from status REJECTED"));

        long offset = sendCommand(eventId, "PAY-REJECTED");

        verify(auditTrail, timeout(DELIVERY.toMillis())).record(
                eq(eventId), eq(GROUP), eq(MAIN), eq(0), eq(offset),
                eq(PaymentNotExecutableException.class.getName()), eq(TRACEPARENT)
        );
        assertThat(endOffset(MAIN + ".retry.1m"))
                .as("a business rejection is not retried blindly")
                .isZero();
        assertThat(endOffset(MAIN + ".retry.15m")).isZero();
    }

    /**
     * KE-04: the retry tiers consume under explicit group ids that the section 8.1 ACL grants and
     * the consumer-lag alerts can name. They are pinned to the ids the previous release (ffe83796)
     * derived, so an upgrade or rollback keeps the committed offsets instead of starting new groups
     * at the earliest offset (PaymentExecutionRetryGroupUpgradeIntegrationTest). The framework DLT
     * container is registered but never started.
     */
    @Test
    @Order(4)
    void retryTiersConsumeUnderExplicitGroupIds() {
        List<String> groupIds = listenerRegistry.getListenerContainers().stream()
                .map(container -> container.getGroupId())
                .toList();

        assertThat(groupIds).containsExactlyInAnyOrder(
                GROUP,
                GROUP + ".retry-60000",
                GROUP + ".retry-900000",
                GROUP + ".dlt",
                "open-finance-payment-execution-v1-dlt-audit"
        );
    }

    private static String utf8(Headers headers, String name) {
        var header = headers.lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    private long sendPoisonPill(UUID eventId) throws Exception {
        Map<String, Object> properties = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString());
        try (KafkaProducer<String, byte[]> producer =
                     new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> poison = new ProducerRecord<>(MAIN, 0, "PAY-1", POISON);
            poison.headers().add("id", eventId.toString().getBytes(StandardCharsets.UTF_8));
            poison.headers().add("traceparent", TRACEPARENT.getBytes(StandardCharsets.UTF_8));
            return producer.send(poison).get().offset();
        }
    }

    private long sendCommand(UUID eventId, String paymentId) throws Exception {
        byte[] command = ("{\"eventId\":\"" + eventId + "\",\"paymentId\":\"" + paymentId + "\","
                + "\"amount\":100.00,\"currency\":\"AED\",\"requestedAt\":\"2026-08-02T10:00:00Z\","
                + "\"traceparent\":\"" + TRACEPARENT + "\"}").getBytes(StandardCharsets.UTF_8);
        Map<String, Object> properties = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString());
        try (KafkaProducer<String, byte[]> producer =
                     new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(MAIN, 0, paymentId, command);
            record.headers().add("id", eventId.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("traceparent", TRACEPARENT.getBytes(StandardCharsets.UTF_8));
            return producer.send(record).get().offset();
        }
    }

    private ConsumerRecord<String, byte[]> awaitDeadLetter(UUID eventId) {
        try (KafkaConsumer<String, byte[]> consumer = rawConsumer()) {
            consumer.subscribe(List.of(MAIN + ".dlt"));
            long deadline = System.nanoTime() + DELIVERY.toNanos();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                    var id = record.headers().lastHeader("id");
                    if (id != null && eventId.toString().equals(new String(id.value(), StandardCharsets.UTF_8))) {
                        return record;
                    }
                }
            }
        }
        throw new AssertionError("dead letter for " + eventId + " not published within " + DELIVERY);
    }

    private long endOffset(String topic) {
        try (KafkaConsumer<String, byte[]> consumer = rawConsumer()) {
            TopicPartition partition = new TopicPartition(topic, 0);
            return consumer.endOffsets(List.of(partition)).get(partition);
        }
    }

    private KafkaConsumer<String, byte[]> rawConsumer() {
        Map<String, Object> properties = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString(),
                ConsumerConfig.GROUP_ID_CONFIG, "routing-it-inspector-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false
        );
        return new KafkaConsumer<>(properties, new StringDeserializer(), new ByteArrayDeserializer());
    }

    private double dltCount() {
        return Optional.ofNullable(meterRegistry.find("open.finance.payment.execution.commands")
                        .tag("outcome", "dlt")
                        .counter())
                .map(Counter::count)
                .orElse(0.0);
    }

    @Configuration
    @Import(PaymentExecutionKafkaConfiguration.class)
    @ComponentScan(basePackageClasses = PaymentExecutionCommandListener.class)
    static class RoutingConfiguration {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        OpenFinanceEventingMetrics openFinanceEventingMetrics(MeterRegistry meterRegistry) {
            return new OpenFinanceEventingMetrics(meterRegistry, Clock.systemUTC());
        }

        /** Every audit write is a first arrival, as the first ON CONFLICT DO NOTHING insert of an event is. */
        @Bean
        JdbcDltAuditTrail jdbcDltAuditTrail() {
            return mock(JdbcDltAuditTrail.class, withSettings().defaultAnswer(invocation ->
                    invocation.getMethod().getReturnType() == DltAuditOutcome.class
                            ? DltAuditOutcome.RECORDED
                            : Answers.RETURNS_DEFAULTS.answer(invocation)));
        }

        /** The consumers run only against the durable inbox; the executor stub stands in for its claim. */
        @Bean
        JdbcEventInbox jdbcEventInbox() {
            return mock(JdbcEventInbox.class);
        }

        @Bean
        IdempotentKafkaMessageExecutor idempotentKafkaMessageExecutor() {
            IdempotentKafkaMessageExecutor executor = mock(IdempotentKafkaMessageExecutor.class);
            when(executor.execute(anyString(), anyString(), any())).thenAnswer(invocation -> {
                invocation.getArgument(2, Runnable.class).run();
                return true;
            });
            return executor;
        }

        @Bean
        PaymentExecutionUseCase paymentExecutionUseCase() {
            return mock(PaymentExecutionUseCase.class);
        }

        @Bean(destroyMethod = "shutdown")
        ThreadPoolTaskScheduler taskScheduler() {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(2);
            scheduler.setThreadNamePrefix("routing-it-");
            return scheduler;
        }
    }
}
