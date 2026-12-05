package com.amanahfi.payments.cbdc.port.out;

import com.amanahfi.payments.cbdc.domain.CbdcDomainEvent;

import java.time.Instant;
import java.util.List;

public interface CbdcEventOutboxPort {

    void publishAndRecord(List<CbdcDomainEvent> events, String traceparent);

    List<RecordedEvent> findByAggregateId(String aggregateId);

    record RecordedEvent(
        String eventId,
        String topic,
        String aggregateId,
        String eventName,
        String ceType,
        String mandateId,
        String traceparent,
        Instant occurredAt
    ) {
    }
}
