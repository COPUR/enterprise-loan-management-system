package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.domain.port.out.ConsentEventPort;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.ConsentOutboxJpaEntity;
import com.enterprise.openfinance.consentauthorization.infrastructure.persistence.ConsentOutboxJpaRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Repository
@ConditionalOnProperty(
        prefix = "openfinance.outbox",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class TransactionalOutboxConsentEventAdapter implements ConsentEventPort {

    private final ConsentOutboxJpaRepository repository;
    private final OutboxEventMetadataProvider metadataProvider;

    public TransactionalOutboxConsentEventAdapter(
            ConsentOutboxJpaRepository repository,
            OutboxEventMetadataProvider metadataProvider) {
        this.repository = repository;
        this.metadataProvider = metadataProvider;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(ConsentLifecycleEvent event) {
        if (repository.existsById(event.eventId())) {
            return;
        }
        OutboxEventMetadata metadata = metadataProvider.metadataFor(event);
        repository.saveAndFlush(new ConsentOutboxJpaEntity(
                event.eventId(),
                event.consentId(),
                "Consent" + titleCase(event.eventType().name()),
                payload(event),
                metadata.tenantId(),
                metadata.correlationId(),
                metadata.causationId(),
                metadata.traceparent(),
                event.occurredAt()));
    }

    private static Map<String, Object> payload(ConsentLifecycleEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", event.eventId().toString());
        payload.put("consentId", event.consentId());
        payload.put("customerId", event.customerId());
        payload.put("participantId", event.participantId());
        payload.put("scopes", event.scopes().stream().sorted().toList());
        payload.put("status", event.status().name());
        payload.put("revocationReason", event.revocationReason());
        payload.put("occurredAt", event.occurredAt().toString());
        return payload;
    }

    private static String titleCase(String value) {
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }
}
