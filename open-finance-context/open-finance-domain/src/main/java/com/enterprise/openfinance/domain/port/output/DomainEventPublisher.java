package com.enterprise.openfinance.domain.port.output;

import com.bank.shared.kernel.domain.DomainEvent;

import java.util.List;
import com.enterprise.openfinance.domain.event.EventPriority;

public interface DomainEventPublisher {
    void publish(DomainEvent event);
    void publishAll(List<DomainEvent> events);
    void publishAllWithPriority(List<DomainEvent> events, EventPriority priority);
}
