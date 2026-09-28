package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;
import com.enterprise.openfinance.paymentinitiation.domain.port.out.PaymentEventPort;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxEntity;
import com.enterprise.openfinance.paymentinitiation.infrastructure.persistence.EventOutboxJpaRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Repository
@ConditionalOnProperty(prefix = "open-finance.persistence", name = "mode", havingValue = "jpa")
public class TransactionalOutboxPaymentEventAdapter implements PaymentEventPort {

    private static final String CONTRACT_NAME = "openfinance.payment-submitted";
    private static final String CONTRACT_VERSION = "1";

    private final EventOutboxJpaRepository repository;
    private final OutboxEventMetadataProvider metadataProvider;

    public TransactionalOutboxPaymentEventAdapter(
            EventOutboxJpaRepository repository,
            OutboxEventMetadataProvider metadataProvider
    ) {
        this.repository = repository;
        this.metadataProvider = metadataProvider;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    @Retryable(
            includes = TransientDataAccessException.class,
            maxRetriesString = "${open-finance.outbox.retry.max-retries:2}",
            delayString = "${open-finance.outbox.retry.delay:25ms}",
            jitterString = "${open-finance.outbox.retry.jitter:10ms}",
            multiplierString = "${open-finance.outbox.retry.multiplier:2.0}",
            maxDelayString = "${open-finance.outbox.retry.max-delay:250ms}",
            timeoutString = "${open-finance.outbox.retry.timeout:1s}"
    )
    public void publishSubmitted(PaymentSubmittedEvent event) {
        UUID eventId = event.eventId();
        if (repository.existsById(eventId)) {
            return;
        }

        OutboxEventMetadata metadata = metadataProvider.metadataFor(event);
        repository.saveAndFlush(new EventOutboxEntity(
                eventId,
                eventId,
                "payment",
                event.paymentId(),
                "PaymentSubmitted",
                CONTRACT_NAME,
                CONTRACT_VERSION,
                payload(event),
                metadata.tenantId(),
                metadata.correlationId(),
                metadata.causationId(),
                metadata.traceparent(),
                "CONFIDENTIAL",
                event.occurredAt(),
                event.occurredAt()
        ));
    }

    /**
     * Builds the public-contract candidate from String, BigDecimal and null values only, so the
     * JSON does not depend on the JSON FormatMapper Hibernate happens to use.
     */
    private static Map<String, Object> payload(PaymentSubmittedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("paymentId", event.paymentId());
        payload.put("consentId", event.consentId());
        payload.put("tppId", event.tppId());
        payload.put("status", event.status().name());
        payload.put("amount", plain(event.amount()));
        payload.put("currency", event.currency());
        payload.put("requestedExecutionDate", isoDate(event.requestedExecutionDate()));
        payload.put("debtorAccountId", event.debtorAccountId());
        payload.put("creditorAccountIdentification", event.creditorAccountIdentification());
        payload.put("occurredAt", DateTimeFormatter.ISO_INSTANT.format(event.occurredAt()));
        return payload;
    }

    // stripTrailingZeros() turns 100.00 into 1E+2; a non-negative scale keeps a plain JSON number.
    private static BigDecimal plain(BigDecimal amount) {
        return amount.scale() < 0 ? amount.setScale(0) : amount;
    }

    // The TPP's business date, written as supplied (yyyy-MM-dd) without time-zone conversion.
    private static String isoDate(LocalDate date) {
        return date == null ? null : date.toString();
    }
}
