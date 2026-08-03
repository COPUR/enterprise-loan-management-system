package com.enterprise.openfinance.consentauthorization.infrastructure.event;

public record OutboxEventMetadata(
        String tenantId,
        String correlationId,
        String causationId,
        String traceparent) {
}
