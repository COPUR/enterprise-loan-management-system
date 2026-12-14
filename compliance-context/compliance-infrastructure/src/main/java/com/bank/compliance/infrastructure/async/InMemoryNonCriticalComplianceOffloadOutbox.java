package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded thread-safe outbox keeping un-dispatched compliance offload events
 * recoverable across executor queue saturation and request retries.
 */
public class InMemoryNonCriticalComplianceOffloadOutbox implements NonCriticalComplianceOffloadOutbox {

    private static final Logger log = LoggerFactory.getLogger(InMemoryNonCriticalComplianceOffloadOutbox.class);
    private static final int DEFAULT_MAX_PENDING = 10_000;

    private final int maxPending;
    private final Map<String, NonCriticalComplianceOffloadEvent> pendingByTransactionId = new ConcurrentHashMap<>();
    private final Deque<String> insertionOrder = new ArrayDeque<>();

    public InMemoryNonCriticalComplianceOffloadOutbox() {
        this(DEFAULT_MAX_PENDING);
    }

    public InMemoryNonCriticalComplianceOffloadOutbox(int maxPending) {
        if (maxPending <= 0) {
            throw new IllegalArgumentException("maxPending must be positive");
        }
        this.maxPending = maxPending;
    }

    @Override
    public synchronized void recordPending(NonCriticalComplianceOffloadEvent event) {
        Objects.requireNonNull(event, "event is required");
        String txId = event.transactionId();
        if (!pendingByTransactionId.containsKey(txId)) {
            while (insertionOrder.size() >= maxPending) {
                String evicted = insertionOrder.pollFirst();
                if (evicted != null && pendingByTransactionId.remove(evicted) != null) {
                    log.warn("Evicted oldest pending compliance offload event txId={} due to capacity={}", evicted, maxPending);
                }
            }
            insertionOrder.addLast(txId);
        }
        pendingByTransactionId.put(txId, event);
    }

    @Override
    public Optional<NonCriticalComplianceOffloadEvent> findPendingByTransactionId(String transactionId) {
        if (transactionId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(pendingByTransactionId.get(transactionId));
    }

    @Override
    public synchronized List<NonCriticalComplianceOffloadEvent> findPending(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return insertionOrder.stream()
                .map(pendingByTransactionId::get)
                .filter(Objects::nonNull)
                .limit(limit)
                .toList();
    }

    @Override
    public synchronized void markDispatched(String transactionId) {
        if (transactionId == null) {
            return;
        }
        if (pendingByTransactionId.remove(transactionId) != null) {
            insertionOrder.remove(transactionId);
        }
    }
}
