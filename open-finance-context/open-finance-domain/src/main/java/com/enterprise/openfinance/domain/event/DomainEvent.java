package com.enterprise.openfinance.domain.event;

import java.util.Map;
import java.time.Instant;

public interface DomainEvent extends com.bank.shared.kernel.domain.DomainEvent {
    String getAggregateId();
    String getAggregateType();
    Instant getOccurredAt();
    String getCorrelationId();
    String getCausationId();
    Map<String, Object> getData();
}