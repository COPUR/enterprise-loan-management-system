package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;

public record CbdcOutboxEvent(
        String ceId,
        String topic,
        String ceType,
        String ceSpecversion,
        String ceSource,
        Instant ceTime,
        String traceparent,
        String mandateId,
        String payloadJson,
        DeliveryStatus deliveryStatus
) {
    public enum DeliveryStatus {
        PENDING,
        PUBLISHED,
        FAILED
    }
}
