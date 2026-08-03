package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.PaymentExecutionCommandMessage;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.retrytopic.DestinationTopic;
import org.springframework.kafka.retrytopic.RetryTopicNamesProviderFactory;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Clock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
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
