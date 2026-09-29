package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.command.ExecutePaymentCommand;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * KE-04 upgrade safety. Environments that ran ffe83796 hold committed offsets for the retry-tier
 * groups the framework derived there ("&lt;group&gt;.retry-60000" and "&lt;group&gt;.retry-900000"). A
 * command that exhausted its retries and was dead-lettered is still in its retry topic, and its
 * payment is still executable, because a failed attempt rolls the inbox claim back. If an upgrade
 * consumed the retry tiers under new group ids, those groups would start at the earliest retained
 * offset (auto.offset.reset=earliest) and execute such commands again, bypassing the governed DLT
 * replay (HLD 14.2: support authorization and four-eyes approval). The retry tiers must therefore
 * resume from the offsets the previous release committed.
 *
 * <p>Before the listener containers start, this test writes the state the previous release left:
 * one dead-lettered command in each retry tier, consumed and committed under the ffe83796 group
 * ids. After startup, a new command in each tier proves both containers consume; the
 * dead-lettered commands must never be executed.
 */
@Tag("integration")
@SpringJUnitConfig(classes = {
        PaymentExecutionRetryRoutingIntegrationTest.RoutingConfiguration.class,
        PaymentExecutionRetryGroupUpgradeIntegrationTest.PreviousReleaseState.class
})
@EmbeddedKafka(
        partitions = 1,
        topics = {
                PaymentExecutionRetryRoutingIntegrationTest.MAIN,
                PaymentExecutionRetryGroupUpgradeIntegrationTest.RETRY_1M,
                PaymentExecutionRetryGroupUpgradeIntegrationTest.RETRY_15M,
                PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".dlt"
        },
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
@TestPropertySource(properties = {
        "open-finance.persistence.mode=jpa",
        "open-finance.kafka.payment-execution.enabled=true",
        "open-finance.kafka.payment-execution.group-id=" + PaymentExecutionRetryGroupUpgradeIntegrationTest.GROUP,
        "open-finance.kafka.payment-execution.concurrency=1",
        "open-finance.kafka.payment-execution.partitions=1"
})
class PaymentExecutionRetryGroupUpgradeIntegrationTest {

    static final String GROUP = "payment-execution-upgrade-it";
    static final String RETRY_1M = PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".retry.1m";
    static final String RETRY_15M = PaymentExecutionRetryRoutingIntegrationTest.MAIN + ".retry.15m";

    /** The retry-tier group ids ffe83796 derived: main group + retryTopicSuffix ".retry" + "-" + delay. */
    static final String PREVIOUS_RELEASE_RETRY_1M_GROUP = GROUP + ".retry-60000";
    static final String PREVIOUS_RELEASE_RETRY_15M_GROUP = GROUP + ".retry-900000";

    static final String DEAD_LETTERED_1M = "PAY-DEAD-LETTERED-1M";
    static final String DEAD_LETTERED_15M = "PAY-DEAD-LETTERED-15M";
    private static final Duration DELIVERY = Duration.ofSeconds(30);

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private PaymentExecutionUseCase paymentExecution;

    @Test
    void retryTiersResumeFromThePreviousReleaseOffsetsAndNeverReExecuteDeadLetteredCommands() throws Exception {
        send(broker, RETRY_1M, "PAY-AFTER-UPGRADE-1M");
        send(broker, RETRY_15M, "PAY-AFTER-UPGRADE-15M");

        verify(paymentExecution, timeout(DELIVERY.toMillis())).execute(payment("PAY-AFTER-UPGRADE-1M"));
        verify(paymentExecution, timeout(DELIVERY.toMillis())).execute(payment("PAY-AFTER-UPGRADE-15M"));
        // Each dead-lettered command precedes its tier's new command, so it has been skipped or run by now.
        verify(paymentExecution, never()).execute(payment(DEAD_LETTERED_1M));
        verify(paymentExecution, never()).execute(payment(DEAD_LETTERED_15M));
    }

    private static ExecutePaymentCommand payment(String paymentId) {
        return argThat(command -> command != null && paymentId.equals(command.paymentId()));
    }

    static long send(EmbeddedKafkaBroker broker, String topic, String paymentId) throws Exception {
        UUID eventId = UUID.randomUUID();
        byte[] command = ("{\"eventId\":\"" + eventId + "\",\"paymentId\":\"" + paymentId + "\","
                + "\"amount\":100.00,\"currency\":\"AED\",\"requestedAt\":\"2026-08-02T10:00:00Z\"}")
                .getBytes(StandardCharsets.UTF_8);
        Map<String, Object> properties = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString());
        try (KafkaProducer<String, byte[]> producer =
                     new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(topic, 0, paymentId, command);
            record.headers().add("id", eventId.toString().getBytes(StandardCharsets.UTF_8));
            return producer.send(record).get().offset();
        }
    }

    /**
     * Deliberately not a @Configuration: the routing configuration component-scans this package, and
     * the seed must not run in the routing test's context.
     */
    static class PreviousReleaseState {

        /**
         * Runs after the singletons exist and before the listener containers start (SmartLifecycle),
         * so the previous release's committed offsets are in place when the retry groups join.
         */
        @Bean
        SmartInitializingSingleton previousReleaseRetryTierState(EmbeddedKafkaBroker broker) {
            return () -> {
                try {
                    long deadLettered1m = send(broker, RETRY_1M, DEAD_LETTERED_1M);
                    long deadLettered15m = send(broker, RETRY_15M, DEAD_LETTERED_15M);
                    try (Admin admin = Admin.create(Map.of(
                            AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, broker.getBrokersAsString()))) {
                        admin.alterConsumerGroupOffsets(PREVIOUS_RELEASE_RETRY_1M_GROUP, Map.of(
                                new TopicPartition(RETRY_1M, 0), new OffsetAndMetadata(deadLettered1m + 1)
                        )).all().get();
                        admin.alterConsumerGroupOffsets(PREVIOUS_RELEASE_RETRY_15M_GROUP, Map.of(
                                new TopicPartition(RETRY_15M, 0), new OffsetAndMetadata(deadLettered15m + 1)
                        )).all().get();
                    }
                } catch (Exception failure) {
                    throw new IllegalStateException("could not seed the previous release's retry-tier offsets", failure);
                }
            };
        }
    }
}
