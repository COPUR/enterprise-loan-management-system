package com.enterprise.openfinance.paymentinitiation.infrastructure.event;

public record OutboxEventMetadata(
        String tenantId,
        String correlationId,
        String causationId,
        String traceparent
) {
}
