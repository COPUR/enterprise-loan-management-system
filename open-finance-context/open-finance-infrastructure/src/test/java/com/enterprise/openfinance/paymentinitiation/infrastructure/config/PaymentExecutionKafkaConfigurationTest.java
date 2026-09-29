package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.PaymentExecutionCommandMessage;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerGroupMetadata;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.retrytopic.DeadLetterPublishingRecovererFactory;
import org.springframework.kafka.retrytopic.DestinationTopic;
import org.springframework.kafka.retrytopic.DestinationTopicResolver;
import org.springframework.kafka.retrytopic.RetryTopicNamesProviderFactory;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.backoff.BackOffExecution;
import org.springframework.util.backoff.ExponentialBackOff;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.nio.charset.StandardCharsets;
import java.time.Clock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class PaymentExecutionKafkaConfigurationTest {

    @Test
    void shouldRunListenerTasksOnVirtualThreadsAndBuildKafkaComponents() throws Exception {
        PaymentExecutionKafkaConfiguration configuration = new PaymentExecutionKafkaConfiguration();
        OpenFinanceEventingMetrics metrics = new OpenFinanceEventingMetrics(
                new SimpleMeterRegistry(), Clock.systemUTC()
        );
        SimpleAsyncTaskExecutor executor = configuration.paymentExecutionVirtualThreadExecutor(metrics);
        try {
            CompletableFuture<Boolean> virtual = new CompletableFuture<>();
            executor.execute(() -> virtual.complete(Thread.currentThread().isVirtual()));
            assertThat(virtual.get(5, TimeUnit.SECONDS)).isTrue();

            ConsumerFactory<String, PaymentExecutionCommandMessage> consumerFactory =
                    configuration.paymentExecutionConsumerFactory(
                            "localhost:9092", "payment-worker", new KafkaClientSecurityProperties()
                    );
            ProducerFactory<String, Object> producerFactory =
                    configuration.paymentExecutionRetryProducerFactory(
                            "localhost:9092", new KafkaClientSecurityProperties()
                    );
            KafkaTemplate<String, Object> template =
                    configuration.paymentExecutionRetryKafkaTemplate(producerFactory);
            ConcurrentKafkaListenerContainerFactory<String, PaymentExecutionCommandMessage> factory =
                    configuration.paymentExecutionKafkaListenerContainerFactory(
                            consumerFactory, executor, 64, 12
            );

            assertThat(template).isNotNull();
            assertThat(PaymentExecutionKafkaConfiguration.effectiveConcurrency(64, 12)).isEqualTo(12);
            assertThat(factory.getContainerProperties().getListenerTaskExecutor()).isSameAs(executor);
            assertThat(factory.getContainerProperties().isObservationEnabled()).isTrue();
            producerFactory.reset();
        } finally {
            executor.close();
        }
    }

    @Test
    void shouldBuildAByteLevelDltAuditConsumerUnderItsOwnGroup() {
        PaymentExecutionKafkaConfiguration configuration = new PaymentExecutionKafkaConfiguration();

        ConsumerFactory<String, byte[]> consumerFactory = configuration.paymentExecutionDltAuditConsumerFactory(
                "localhost:9092", "payment-worker-dlt-audit", new KafkaClientSecurityProperties()
        );
        ConcurrentKafkaListenerContainerFactory<String, byte[]> factory =
                configuration.paymentExecutionDltAuditContainerFactory(consumerFactory);
        ConcurrentMessageListenerContainer<String, byte[]> container = factory.createContainer("payment.dlt");

        assertThat(consumerFactory.getConfigurationProperties())
                .containsEntry(ConsumerConfig.GROUP_ID_CONFIG, "payment-worker-dlt-audit")
                .containsEntry(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false)
                .containsEntry(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest")
                .containsEntry(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed")
                .containsEntry(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 50)
                .containsEntry("security.protocol", "PLAINTEXT");
        assertThat(consumerFactory.getKeyDeserializer()).isInstanceOf(StringDeserializer.class);
        assertThat(consumerFactory.getValueDeserializer())
                .as("raw bytes can never fail to deserialize, so a poison pill cannot loop in the audit consumer")
                .isInstanceOf(ByteArrayDeserializer.class);
        assertThat(container.getConcurrency()).isEqualTo(1);
        assertThat(container.getContainerProperties().getAckMode()).isEqualTo(ContainerProperties.AckMode.RECORD);
        assertThat(container.getContainerProperties().isObservationEnabled()).isTrue();
        assertThat(container.getCommonErrorHandler()).isInstanceOf(DefaultErrorHandler.class);
    }

    @Test
    void dltAuditBackOffRetriesUntilTheDatabaseReturnsAndStaysBelowThePollInterval() {
        ExponentialBackOff backOff = PaymentExecutionKafkaConfiguration.dltAuditBackOff();
        BackOffExecution execution = backOff.start();

        assertThat(execution.nextBackOff()).isEqualTo(1_000L);
        assertThat(execution.nextBackOff()).isEqualTo(2_000L);
        for (int attempt = 0; attempt < 1_000; attempt++) {
            assertThat(execution.nextBackOff())
                    .as("audit evidence is never skipped while the database is down")
                    .isNotEqualTo(BackOffExecution.STOP)
                    .isLessThanOrEqualTo(60_000L);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void dltRecovererExcludesMessageAndStacktraceHeaders() throws Exception {
        DeadLetterPublishingRecovererFactory recovererFactory =
                spy(new DeadLetterPublishingRecovererFactory(mock(DestinationTopicResolver.class)));
        // Invoked the way RetryTopicConfigurationSupport applies it when it builds the retry topology.
        Consumer<DeadLetterPublishingRecovererFactory> configurer = ReflectionTestUtils.invokeMethod(
                new PaymentExecutionKafkaConfiguration(), "configureDeadLetterPublishingContainerFactory"
        );
        configurer.accept(recovererFactory);
        ArgumentCaptor<Consumer<DeadLetterPublishingRecoverer>> customizers = ArgumentCaptor.captor();
        verify(recovererFactory, atMostOnce()).setDeadLetterPublishingRecovererCustomizer(customizers.capture());

        KafkaOperations<Object, Object> template = mock(KafkaOperations.class);
        when(template.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                template, (record, exception) -> new TopicPartition("payment.dlt", 0)
        );
        customizers.getAllValues().forEach(customizer -> customizer.accept(recoverer));
        org.apache.kafka.clients.consumer.Consumer<String, byte[]> consumer =
                mock(org.apache.kafka.clients.consumer.Consumer.class);
        when(consumer.groupMetadata()).thenReturn(new ConsumerGroupMetadata("payment-worker"));

        recoverer.accept(
                new ConsumerRecord<>("payment", 0, 42L, "PAY-1", "{}".getBytes(StandardCharsets.UTF_8)),
                consumer,
                new ListenerExecutionFailedException(
                        "listener failed", new IllegalStateException("debtor AE120001000000123456789 rejected")
                )
        );

        ArgumentCaptor<ProducerRecord<Object, Object>> published = ArgumentCaptor.captor();
        verify(template).send(published.capture());
        Headers headers = published.getValue().headers();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_EXCEPTION_FQCN)).isNotNull();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN)).isNotNull();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC)).isNotNull();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET)).isNotNull();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_EXCEPTION_MESSAGE)).isNull();
        assertThat(headers.lastHeader(KafkaHeaders.DLT_EXCEPTION_STACKTRACE)).isNull();
        for (Header header : headers) {
            assertThat(header.key()).doesNotContain("message").doesNotContain("stacktrace");
            assertThat(new String(header.value(), StandardCharsets.UTF_8)).doesNotContain("AE120001000000123456789");
        }
    }

    @Test
    void shouldMapRetryDelaysToProvisionedTopicNames() {
        PaymentExecutionKafkaConfiguration configuration = new PaymentExecutionKafkaConfiguration();
        DestinationTopic.Properties main = properties(true, false, false, 0);
        DestinationTopic.Properties retryOneMinute = properties(false, true, false, 60_000);
        DestinationTopic.Properties retryFifteenMinutes = properties(false, true, false, 900_000);
        DestinationTopic.Properties dlt = properties(false, false, true, 0);

        assertThat(PaymentExecutionKafkaConfiguration.topicName("payment", main)).isEqualTo("payment");
        assertThat(PaymentExecutionKafkaConfiguration.topicName("payment", retryOneMinute))
                .isEqualTo("payment.retry.1m");
        assertThat(PaymentExecutionKafkaConfiguration.topicName("payment", retryFifteenMinutes))
                .isEqualTo("payment.retry.15m");
        assertThat(PaymentExecutionKafkaConfiguration.topicName("payment", dlt)).isEqualTo("payment.dlt");

        RetryTopicNamesProviderFactory providerFactory = configuration
                .createComponentFactory()
                .retryTopicNamesProviderFactory();
        assertThat(providerFactory.createRetryTopicNamesProvider(retryOneMinute).getTopicName("payment"))
                .isEqualTo("payment.retry.1m");
    }

    /**
     * The explicit retry-tier group ids are the ids ffe83796 derived (main group + ".retry-" + delay,
     * ".dlt"), so committed offsets survive an upgrade or a rollback (KE-04, HLD 14.2 and 24).
     */
    @Test
    void shouldGiveEachRetryTierAnExplicitConsumerGroup() {
        DestinationTopic.Properties main = properties(true, false, false, 0);
        DestinationTopic.Properties retryOneMinute = properties(false, true, false, 60_000);
        DestinationTopic.Properties retryFifteenMinutes = properties(false, true, false, 900_000);
        DestinationTopic.Properties dlt = properties(false, false, true, 0);

        assertThat(PaymentExecutionKafkaConfiguration.groupId("payment-group", main)).isEqualTo("payment-group");
        assertThat(PaymentExecutionKafkaConfiguration.groupId("payment-group", retryOneMinute))
                .isEqualTo("payment-group.retry-60000");
        assertThat(PaymentExecutionKafkaConfiguration.groupId("payment-group", retryFifteenMinutes))
                .isEqualTo("payment-group.retry-900000");
        assertThat(PaymentExecutionKafkaConfiguration.groupId("payment-group", dlt)).isEqualTo("payment-group.dlt");
        assertThatThrownBy(() -> PaymentExecutionKafkaConfiguration.groupId(
                "payment-group", properties(false, true, false, 5_000)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRejectInvalidConcurrencyAndUnknownDelay() {
        assertThatThrownBy(() -> PaymentExecutionKafkaConfiguration.effectiveConcurrency(0, 12))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PaymentExecutionKafkaConfiguration.effectiveConcurrency(1, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(PaymentExecutionKafkaConfiguration.effectiveConcurrency(8, 12)).isEqualTo(8);
        assertThatThrownBy(() -> PaymentExecutionKafkaConfiguration.topicName(
                "payment", properties(false, true, false, 1234)
        )).isInstanceOf(IllegalStateException.class);
    }

    private static DestinationTopic.Properties properties(
            boolean main,
            boolean retry,
            boolean dlt,
            long delay
    ) {
        DestinationTopic.Properties properties = mock(DestinationTopic.Properties.class);
        when(properties.isMainEndpoint()).thenReturn(main);
        when(properties.isRetryTopic()).thenReturn(retry);
        when(properties.isDltTopic()).thenReturn(dlt);
        when(properties.suffix()).thenReturn(".retry");
        when(properties.delay()).thenReturn(delay);
        return properties;
    }
}
