package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

@Component
public class OutboxEventMetadataProvider {

    public OutboxEventMetadata metadataFor(ConsentLifecycleEvent event) {
        return new OutboxEventMetadata(
                valueOrDefault("tenant_id", "default"),
                valueOrDefault("correlation_id", event.eventId().toString()),
                MDC.get("causation_id"),
                MDC.get("traceparent"));
    }

    private static String valueOrDefault(String key, String fallback) {
        String value = MDC.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
