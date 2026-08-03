package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

import com.enterprise.openfinance.paymentinitiation.domain.event.PaymentSubmittedEvent;

@FunctionalInterface
public interface OutboxEventMetadataProvider {
    OutboxEventMetadata metadataFor(PaymentSubmittedEvent event);
}
