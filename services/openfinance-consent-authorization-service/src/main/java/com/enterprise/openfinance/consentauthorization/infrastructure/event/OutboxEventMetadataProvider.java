package com.enterprise.openfinance.consentauthorization.infrastructure.event;

import com.enterprise.openfinance.consentauthorization.domain.event.ConsentLifecycleEvent;
import com.enterprise.openfinance.consentauthorization.infrastructure.config.TenancyProperties;
import com.enterprise.openfinance.consentauthorization.infrastructure.observability.EventContextKeys;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Supplies the outbox context headers (outbox HLD section 10.1, ADR-008) from the event context that
 * {@code OpenFinanceEventContextFilter} validated. Only that filter (and system jobs acting for the deployment)
 * write the tenant key, always with the configured tenant, so the configured tenant is also the fallback and the
 * literal {@code default} is never emitted. A system-initiated event without a request correlates to itself.
 */
@Component
public class OutboxEventMetadataProvider {

    private final TenancyProperties tenancy;

    public OutboxEventMetadataProvider(TenancyProperties tenancy) {
        this.tenancy = tenancy;
    }

    public OutboxEventMetadata metadataFor(ConsentLifecycleEvent event) {
        return new OutboxEventMetadata(
                valueOrDefault(EventContextKeys.TENANT_ID, tenancy.tenantId()),
                valueOrDefault(EventContextKeys.CORRELATION_ID, event.eventId().toString()),
                MDC.get(EventContextKeys.CAUSATION_ID),
                MDC.get(EventContextKeys.TRACEPARENT));
    }

    private static String valueOrDefault(String key, String fallback) {
        String value = MDC.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
