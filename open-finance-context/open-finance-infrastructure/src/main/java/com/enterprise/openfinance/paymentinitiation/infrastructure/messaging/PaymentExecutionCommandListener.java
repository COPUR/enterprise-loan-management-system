package com.enterprise.openfinance.paymentinitiation.infrastructure.messaging;

import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentExecutionContractException;
import com.enterprise.openfinance.paymentinitiation.domain.exception.PaymentNotExecutableException;
import com.enterprise.openfinance.paymentinitiation.domain.port.in.PaymentExecutionUseCase;
import com.enterprise.openfinance.paymentinitiation.infrastructure.config.PaymentExecutionKafkaConfiguration;
import com.enterprise.openfinance.paymentinitiation.infrastructure.observability.OpenFinanceEventingMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.DependsOn;
import org.springframework.kafka.annotation.BackOff;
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
@DependsOn(PaymentExecutionKafkaConfiguration.PERSISTENCE_GUARD)
public class PaymentExecutionCommandListener {

    static final String LISTENER_ID = "payment-execution-command-listener";

    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentExecutionCommandListener.class);

    private final IdempotentKafkaMessageExecutor messages;
    private final PaymentExecutionUseCase paymentExecution;
    private final OpenFinanceEventingMetrics metrics;
    private final String consumerGroup;

    public PaymentExecutionCommandListener(
            IdempotentKafkaMessageExecutor messages,
            PaymentExecutionUseCase paymentExecution,
            OpenFinanceEventingMetrics metrics,
            @Value("${open-finance.kafka.payment-execution.group-id:open-finance-payment-execution-v1}")
            String consumerGroup
    ) {
        this.messages = messages;
        this.paymentExecution = paymentExecution;
        this.metrics = metrics;
        this.consumerGroup = consumerGroup;
    }

    /**
     * The framework DLT handler is not started: it would reuse the command deserializer and fail
     * again on poison bytes. PaymentExecutionDltAuditListener audits the DLT at byte level instead.
     * Contract, deserialization and not-executable failures cannot succeed later, so they skip the
     * retry tiers; the DLT audit row is their explicit outcome (HLD 14.1). Two tiers (1m, 15m) are
     * used until the command carries an expiry (HLD 12.4, XD-06).
     */
    @RetryableTopic(
            attempts = "3",
            backOff = @BackOff(delay = 60_000, multiplier = 15.0, maxDelay = 900_000),
            kafkaTemplate = "paymentExecutionRetryKafkaTemplate",
            listenerContainerFactory = "paymentExecutionKafkaListenerContainerFactory",
            autoCreateTopics = "false",
            retryTopicSuffix = ".retry",
            dltTopicSuffix = ".dlt",
            exclude = {
                    PaymentExecutionContractException.class,
                    PaymentNotExecutableException.class,
                    DeserializationException.class
            },
            traversingCauses = "true",
            dltStrategy = DltStrategy.FAIL_ON_ERROR,
            autoStartDltHandler = "false"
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
}
