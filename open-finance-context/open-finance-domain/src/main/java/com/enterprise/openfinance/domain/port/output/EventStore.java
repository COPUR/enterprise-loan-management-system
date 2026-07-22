package com.enterprise.openfinance.domain.port.output;

import com.bank.shared.kernel.domain.DomainEvent;

import java.util.List;

public interface EventStore {
    void save(DomainEvent event);
    void saveEvents(String aggregateId, List<DomainEvent> events, Long version);
    List<DomainEvent> getEvents(String aggregateId);
}
