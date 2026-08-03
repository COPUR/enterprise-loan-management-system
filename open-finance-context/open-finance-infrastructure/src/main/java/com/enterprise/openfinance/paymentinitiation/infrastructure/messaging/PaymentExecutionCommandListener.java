package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.DltStrategy;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        prefix = "open-finance.kafka.payment-execution",
        name = "enabled",
        havingValue = "true"
)
public class PaymentExecutionCommandListener {

    static final String LISTENER_ID = "payment-execution-command-listener";

    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentExecutionCommandListener.class);

    private final IdempotentKafkaMessageExecutor messages;
    private final PaymentExecutionUseCase paymentExecution;
    private final JdbcDltAuditTrail dltAuditTrail;
    private final OpenFinanceEventingMetrics metrics;
    private final String consumerGroup;

    public PaymentExecutionCommandListener(
            IdempotentKafkaMessageExecutor messages,
            PaymentExecutionUseCase paymentExecution,
            JdbcDltAuditTrail dltAuditTrail,
            OpenFinanceEventingMetrics metrics,
            @Value("${open-finance.kafka.payment-execution.group-id:open-finance-payment-execution-v1}")
            String consumerGroup
    ) {
        this.messages = messages;
        this.paymentExecution = paymentExecution;
        this.dltAuditTrail = dltAuditTrail;
        this.metrics = metrics;
        this.consumerGroup = consumerGroup;
    }

    @RetryableTopic(
            attempts = "3",
            backOff = @BackOff(delay = 60_000, multiplier = 15.0, maxDelay = 900_000),
            kafkaTemplate = "paymentExecutionRetryKafkaTemplate",
            listenerContainerFactory = "paymentExecutionKafkaListenerContainerFactory",
            autoCreateTopics = "false",
            retryTopicSuffix = ".retry",
            dltTopicSuffix = ".dlt",
            exclude = {PaymentExecutionContractException.class, DeserializationException.class},
            traversingCauses = "true",
            dltStrategy = DltStrategy.FAIL_ON_ERROR,
            autoStartDltHandler = "true"
    )
    @KafkaListener(
            id = LISTENER_ID,
            topics = "${open-finance.kafka.payment-execution.topic:openfinance.command.payment-execution.v1}",
            groupId = "${open-finance.kafka.payment-execution.group-id:open-finance-payment-execution-v1}",
            containerFactory = "paymentExecutionKafkaListenerContainerFactory"
    )
    public void consume(
            PaymentExecutionCommandMessage command,
            @Header(KafkaHeaders.RECEIVED_KEY) String paymentKey
    ) {
        long startedNanos = metrics.startProcessing();
        metrics.recordQueueDelay(command.requestedAt());
        try {
            if (!command.paymentId().equals(paymentKey)) {
                throw new PaymentExecutionContractException("Kafka key must match paymentId");
            }

            boolean processed = messages.execute(
                    command.eventId().toString(),
                    consumerGroup,
                    () -> paymentExecution.execute(command.toCommand())
            );
            if (processed) {
                metrics.recordOutcome("processed");
            } else {
                metrics.recordOutcome("duplicate");
                LOGGER.atDebug()
                        .addKeyValue("event_id", command.eventId())
                        .log("Ignoring duplicate payment execution command");
            }
        } catch (RuntimeException failure) {
            metrics.recordOutcome("failed");
            throw failure;
        } finally {
            metrics.finishProcessing(startedNanos);
        }
    }

    @DltHandler
    public void handleDlt(
            PaymentExecutionCommandMessage command,
            @Header(name = KafkaHeaders.ORIGINAL_TOPIC, required = false) String originalTopic,
            @Header(name = KafkaHeaders.ORIGINAL_PARTITION, required = false) Integer originalPartition,
            @Header(name = KafkaHeaders.ORIGINAL_OFFSET, required = false) Long originalOffset,
            @Header(name = KafkaHeaders.EXCEPTION_FQCN, required = false) String exceptionType
    ) {
        dltAuditTrail.record(
                command.eventId(), consumerGroup, originalTopic, originalPartition,
                originalOffset, exceptionType, command.traceparent()
        );
        metrics.recordOutcome("dlt");
        LOGGER.atError()
                .addKeyValue("event_id", command.eventId())
                .addKeyValue("kafka_original_topic", originalTopic)
                .addKeyValue("kafka_original_partition", originalPartition)
                .addKeyValue("kafka_original_offset", originalOffset)
                .addKeyValue("exception_type", exceptionType)
                .log("Payment execution command moved to DLT");
    }
}
