package com.bank.compliance.domain.port.out;

import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;

import java.util.List;
import java.util.Optional;

/**
 * Durable/recoverable outbox port for pending non-critical compliance offload events
 * when asynchronous submission is temporarily rejected or interrupted.
 */
public interface NonCriticalComplianceOffloadOutbox {
    void recordPending(NonCriticalComplianceOffloadEvent event);

    Optional<NonCriticalComplianceOffloadEvent> findPendingByTransactionId(String transactionId);

    List<NonCriticalComplianceOffloadEvent> findPending(int limit);

    void markDispatched(String transactionId);
}
