package com.enterprise.openfinance.paymentinitiation.infrastructure.config;

import com.enterprise.openfinance.paymentinitiation.infrastructure.messaging.PaymentExecutionCommandMessage;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.KafkaListenerEndpoint;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.retrytopic.DeadLetterPublishingRecovererFactory;
import org.springframework.kafka.retrytopic.DestinationTopic;
import org.springframework.kafka.retrytopic.RetryTopicComponentFactory;
import org.springframework.kafka.retrytopic.RetryTopicConfigurationSupport;
import org.springframework.kafka.retrytopic.RetryTopicNamesProviderFactory;
import org.springframework.kafka.retrytopic.SuffixingRetryTopicNamesProviderFactory;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.util.backoff.ExponentialBackOff;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

@Configuration(proxyBeanMethods = false)
@EnableKafka
@EnableConfigurationProperties(KafkaClientSecurityProperties.class)
@Import(PersistenceModeConfiguration.class)
@ConditionalOnProperty(
        prefix = "open-finance.kafka.payment-execution",
        name = "enabled",
        havingValue = "true"
)
public class PaymentExecutionKafkaConfiguration extends RetryTopicConfigurationSupport {

    static final long ONE_MINUTE_MILLIS = 60_000L;
    static final long FIFTEEN_MINUTES_MILLIS = 900_000L;

    /** Referenced by the listeners' @DependsOn, so this check runs before they resolve their adapters. */
    public static final String PERSISTENCE_GUARD = "paymentExecutionPersistenceGuard";

    /**
     * A consumer must claim the durable PostgreSQL inbox in its business transaction (HLD § 13), so
     * the listeners refuse to start without a durable persistence mode instead of failing later on
     * a missing inbox bean.
     */
    @Bean(PERSISTENCE_GUARD)
    InitializingBean paymentExecutionPersistenceGuard(PersistenceProperties persistence) {
        return () -> {
            if (!persistence.mode().isDurable()) {
                throw new IllegalStateException(
                        "open-finance.kafka.payment-execution.enabled=true requires open-finance.persistence.mode="
                                + "jdbc or jpa (durable inbox, HLD 13)");
            }
        };
    }

    @Bean(destroyMethod = "close")
    SimpleAsyncTaskExecutor paymentExecutionVirtualThreadExecutor(OpenFinanceEventingMetrics metrics) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("payment-execution-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskTerminationTimeout(30_000);
        executor.setTaskDecorator(metrics::instrumentVirtualThread);
        return executor;
    }

    @Bean
    ConsumerFactory<String, PaymentExecutionCommandMessage> paymentExecutionConsumerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${open-finance.kafka.payment-execution.group-id:open-finance-payment-execution-v1}")
            String consumerGroup,
            KafkaClientSecurityProperties security
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, consumerGroup);
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");
        properties.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 100);
        security.applyTo(properties);

        JacksonJsonDeserializer<PaymentExecutionCommandMessage> commandDeserializer =
                new JacksonJsonDeserializer<>(PaymentExecutionCommandMessage.class, false);
        commandDeserializer.addTrustedPackages("com.enterprise.openfinance.paymentinitiation.infrastructure.messaging");

        return new DefaultKafkaConsumerFactory<>(
                properties,
                new ErrorHandlingDeserializer<>(new StringDeserializer()),
                new ErrorHandlingDeserializer<>(commandDeserializer)
        );
    }

    /**
     * The DLT audit consumer reads raw bytes under its own group, so DLT access can be granted
     * separately from the command consumer and a poison pill can never fail deserialization here.
     */
    @Bean
    ConsumerFactory<String, byte[]> paymentExecutionDltAuditConsumerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            @Value("${open-finance.kafka.payment-execution.dlt-audit-group-id:open-finance-payment-execution-v1-dlt-audit}")
            String auditGroup,
            KafkaClientSecurityProperties security
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, auditGroup);
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");
        properties.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 50);
        security.applyTo(properties);
        return new DefaultKafkaConsumerFactory<>(properties, new StringDeserializer(), new ByteArrayDeserializer());
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, byte[]> paymentExecutionDltAuditContainerFactory(
            ConsumerFactory<String, byte[]> paymentExecutionDltAuditConsumerFactory
    ) {
        ConcurrentKafkaListenerContainerFactory<String, byte[]> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(paymentExecutionDltAuditConsumerFactory);
        factory.setConcurrency(1);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.getContainerProperties().setObservationEnabled(true);
        factory.setCommonErrorHandler(new DefaultErrorHandler(dltAuditBackOff()));
        return factory;
    }

    /**
     * Retries an audit insert until the database is back, so DLT evidence is never skipped; the
     * 60s cap keeps each pause well below max.poll.interval.ms.
     */
    static ExponentialBackOff dltAuditBackOff() {
        ExponentialBackOff backOff = new ExponentialBackOff(1_000L, 2.0);
        backOff.setMaxInterval(60_000L);
        return backOff;
    }

    /**
     * Retry and DLT records keep the exception class, cause class and transport coordinates, but not
     * the exception message or stack trace, which can quote payload values (HLD 14.2).
     */
    @Override
    protected Consumer<DeadLetterPublishingRecovererFactory> configureDeadLetterPublishingContainerFactory() {
        return factory -> factory.setDeadLetterPublishingRecovererCustomizer(recoverer -> recoverer.excludeHeader(
                DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd.EX_MSG,
                DeadLetterPublishingRecoverer.HeaderNames.HeadersToAdd.EX_STACKTRACE
        ));
    }

    @Bean
    ProducerFactory<String, Object> paymentExecutionRetryProducerFactory(
            @Value("${spring.kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
            KafkaClientSecurityProperties security
    ) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ProducerConfig.ACKS_CONFIG, "all");
        properties.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        properties.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        properties.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 120_000);
        security.applyTo(properties);

        DelegatingByTypeSerializer valueSerializer = new DelegatingByTypeSerializer(Map.of(
                byte[].class, new ByteArraySerializer(),
                Object.class, new JacksonJsonSerializer<>()
        ), true);
        return new DefaultKafkaProducerFactory<>(
                properties,
                new StringSerializer(),
                valueSerializer
        );
    }

    @Bean
    KafkaTemplate<String, Object> paymentExecutionRetryKafkaTemplate(
            ProducerFactory<String, Object> paymentExecutionRetryProducerFactory
    ) {
        KafkaTemplate<String, Object> template = new KafkaTemplate<>(paymentExecutionRetryProducerFactory);
        template.setObservationEnabled(true);
        return template;
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<String, PaymentExecutionCommandMessage>
    paymentExecutionKafkaListenerContainerFactory(
            ConsumerFactory<String, PaymentExecutionCommandMessage> paymentExecutionConsumerFactory,
            SimpleAsyncTaskExecutor paymentExecutionVirtualThreadExecutor,
            @Value("${open-finance.kafka.payment-execution.concurrency:8}") int configuredConcurrency,
            @Value("${open-finance.kafka.payment-execution.partitions:12}") int partitionCount
    ) {
        ConcurrentKafkaListenerContainerFactory<String, PaymentExecutionCommandMessage> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(paymentExecutionConsumerFactory);
        factory.setConcurrency(effectiveConcurrency(configuredConcurrency, partitionCount));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.getContainerProperties().setListenerTaskExecutor(paymentExecutionVirtualThreadExecutor);
        factory.getContainerProperties().setObservationEnabled(true);
        return factory;
    }

    static int effectiveConcurrency(int configuredConcurrency, int partitionCount) {
        if (configuredConcurrency < 1) {
            throw new IllegalArgumentException("Kafka consumer concurrency must be positive");
        }
        if (partitionCount < 1) {
            throw new IllegalArgumentException("Kafka topic partition count must be positive");
        }
        return Math.min(configuredConcurrency, partitionCount);
    }

    static String topicName(String mainTopic, DestinationTopic.Properties properties) {
        if (properties.isMainEndpoint()) {
            return mainTopic;
        }
        if (properties.isDltTopic()) {
            return mainTopic + ".dlt";
        }
        if (properties.isRetryTopic() && properties.delay() == ONE_MINUTE_MILLIS) {
            return mainTopic + ".retry.1m";
        }
        if (properties.isRetryTopic() && properties.delay() == FIFTEEN_MINUTES_MILLIS) {
            return mainTopic + ".retry.15m";
        }
        throw new IllegalStateException("Unsupported payment execution retry delay: " + properties.delay());
    }

    /**
     * Explicit consumer group per retry tier, so ACL grants and lag alerts can name every group the
     * provider uses (HLD 18.2, 21.3), and a spring-kafka upgrade cannot rename them silently.
     *
     * <p>The ids are pinned to the ones ffe83796 derived (main group + ".retry-" + delay in ms, and
     * ".dlt"). A retry group is keyed by its committed offsets: a renamed group starts at the earliest
     * retained offset (auto.offset.reset=earliest) and would execute again commands that exhausted
     * their retries and were dead-lettered, whose payments are still executable because a failed
     * attempt rolls the inbox claim back. That bypasses the governed DLT replay (HLD 14.2) and breaks
     * rollback to the previous consumer path (HLD 24). Renaming these ids, or the main group id,
     * needs a governed offset migration first (deployment guide § 8.1). The framework DLT endpoint is
     * never started (the byte-level audit listener reads the DLT under its own group).
     */
    static String groupId(String mainGroup, DestinationTopic.Properties properties) {
        if (properties.isMainEndpoint()) {
            return mainGroup;
        }
        if (properties.isDltTopic()) {
            return mainGroup + ".dlt";
        }
        if (properties.isRetryTopic() && properties.delay() == ONE_MINUTE_MILLIS) {
            return mainGroup + ".retry-60000";
        }
        if (properties.isRetryTopic() && properties.delay() == FIFTEEN_MINUTES_MILLIS) {
            return mainGroup + ".retry-900000";
        }
        throw new IllegalStateException("Unsupported payment execution retry delay: " + properties.delay());
    }

    @Override
    protected RetryTopicComponentFactory createComponentFactory() {
        return new RetryTopicComponentFactory() {
            @Override
            public RetryTopicNamesProviderFactory retryTopicNamesProviderFactory() {
                return properties -> new SuffixingRetryTopicNamesProviderFactory.SuffixingRetryTopicNamesProvider(
                        properties
                ) {
                    @Override
                    public String getTopicName(String topic) {
                        return PaymentExecutionKafkaConfiguration.topicName(topic, properties);
                    }

                    @Override
                    public String getGroupId(KafkaListenerEndpoint endpoint) {
                        String mainGroup = endpoint.getGroupId();
                        return mainGroup == null
                                ? super.getGroupId(endpoint)
                                : PaymentExecutionKafkaConfiguration.groupId(mainGroup, properties);
                    }
                };
            }
        };
    }
}
