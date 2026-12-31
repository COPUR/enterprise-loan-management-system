package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Spring event consumer processing non-critical compliance offload checks
 * with bounded in-memory audit state and preserved W3C traceparent correlation.
 */
public class NonCriticalComplianceOffloadConsumer {

    private static final Logger log = LoggerFactory.getLogger(NonCriticalComplianceOffloadConsumer.class);
    private static final int DEFAULT_MAX_RETAINED_TRANSACTIONS = 1024;

    private final int maxRetainedTransactions;
    private final AtomicLong processedCheckCounter = new AtomicLong();
    private final Map<String, AuditRecord> auditByTransactionId = new ConcurrentHashMap<>();
    private final Deque<String> insertionOrder = new ArrayDeque<>();

    public NonCriticalComplianceOffloadConsumer() {
        this(DEFAULT_MAX_RETAINED_TRANSACTIONS);
    }

    public NonCriticalComplianceOffloadConsumer(int maxRetainedTransactions) {
        if (maxRetainedTransactions <= 0) {
            throw new IllegalArgumentException("maxRetainedTransactions must be positive");
        }
        this.maxRetainedTransactions = maxRetainedTransactions;
    }

    @EventListener
    public void consume(NonCriticalComplianceOffloadEvent event) {
        Objects.requireNonNull(event, "event is required");
        for (String checkId : event.offloadedChecks()) {
            executeNonCriticalCheck(event, checkId);
            processedCheckCounter.incrementAndGet();
        }
        recordBoundedAudit(event);
    }

    public long processedCheckCount() {
        return processedCheckCounter.get();
    }

    public List<String> processedChecksForTransaction(String transactionId) {
        AuditRecord record = auditByTransactionId.get(transactionId);
        return record == null ? List.of() : record.checks();
    }

    public Optional<String> lastTraceparentForTransaction(String transactionId) {
        AuditRecord record = auditByTransactionId.get(transactionId);
        return record == null ? Optional.empty() : Optional.of(record.traceparent());
    }

    public int retainedTransactionCount() {
        return auditByTransactionId.size();
    }

    private void executeNonCriticalCheck(NonCriticalComplianceOffloadEvent event, String checkId) {
        String category = switch (checkId) {
            case "REGULATORY_BEHAVIORAL_ANALYTICS" -> "behavioral-analytics";
            case "PEP_PERIODIC_ENRICHMENT_AUDIT" -> "pep-enrichment";
            case "ENHANCED_DUE_DILIGENCE_REPORT" -> "edd-reporting";
            default -> "extensible-audit";
        };
        log.info(
                "Processed non-critical check checkId={} category={} eventId={} txId={} customerId={} tier={} decision={} traceparent={}",
                checkId,
                category,
                event.eventId(),
                event.transactionId(),
                event.customerId(),
                event.executionTier(),
                event.decision(),
                event.traceparent()
        );
    }

    private synchronized void recordBoundedAudit(NonCriticalComplianceOffloadEvent event) {
        String txId = event.transactionId();
        if (!auditByTransactionId.containsKey(txId)) {
            while (insertionOrder.size() >= maxRetainedTransactions) {
                String oldestTxId = insertionOrder.pollFirst();
                if (oldestTxId != null) {
                    auditByTransactionId.remove(oldestTxId);
                }
            }
            insertionOrder.addLast(txId);
        }
        auditByTransactionId.put(txId, new AuditRecord(List.copyOf(event.offloadedChecks()), event.traceparent()));
    }

    private record AuditRecord(List<String> checks, String traceparent) {
    }
}
