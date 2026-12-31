package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.in.ComplianceScreeningUseCase;
import com.bank.compliance.domain.port.in.TieredComplianceOutcome;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadOutbox;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.domain.tier.ComplianceCheckTier;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public class ComplianceScreeningService implements ComplianceScreeningUseCase {
    private static final Logger LOG = Logger.getLogger(ComplianceScreeningService.class.getName());
    private static final int MAX_RECOVERY_BATCH = 500;
    private static final NonCriticalComplianceOffloadPort NO_OP_OFFLOAD = event -> { };

    private final ComplianceRuleService ruleService;
    private final ComplianceResultRepository repository;
    private final TieredComplianceStrategy tieredStrategy;
    private final NonCriticalComplianceOffloadPort offloadPort;
    private final NonCriticalComplianceOffloadOutbox offloadOutbox;

    public ComplianceScreeningService(ComplianceRuleService ruleService, ComplianceResultRepository repository) {
        this(ruleService, repository, new TieredComplianceStrategy(ruleService), NO_OP_OFFLOAD, new BoundedInMemoryOutbox());
    }

    public ComplianceScreeningService(
            ComplianceRuleService ruleService,
            ComplianceResultRepository repository,
            TieredComplianceStrategy tieredStrategy,
            NonCriticalComplianceOffloadPort offloadPort
    ) {
        this(ruleService, repository, tieredStrategy, offloadPort, new BoundedInMemoryOutbox());
    }

    public ComplianceScreeningService(
            ComplianceRuleService ruleService,
            ComplianceResultRepository repository,
            TieredComplianceStrategy tieredStrategy,
            NonCriticalComplianceOffloadPort offloadPort,
            NonCriticalComplianceOffloadOutbox offloadOutbox
    ) {
        this.ruleService = Objects.requireNonNull(ruleService, "ruleService is required");
        this.repository = Objects.requireNonNull(repository, "repository is required");
        this.tieredStrategy = tieredStrategy != null
                ? tieredStrategy
                : new TieredComplianceStrategy(this.ruleService);
        this.offloadPort = offloadPort != null ? offloadPort : NO_OP_OFFLOAD;
        this.offloadOutbox = offloadOutbox != null ? offloadOutbox : new BoundedInMemoryOutbox();
    }

    @Override
    public ComplianceResult screen(ComplianceScreeningCommand command) {
        Optional<ComplianceResult> existing = repository.findByTransactionId(command.transactionId());
        if (existing.isPresent()) {
            return existing.get();
        }

        ComplianceResult result = ruleService.screen(command);
        return repository.save(result);
    }

    /**
     * Executes critical compliance controls synchronously and offloads non-critical
     * enrichment and reporting checks asynchronously while preserving W3C traceparent.
     * Pending offload events stay recorded in the outbox so retries and recovery sweeps
     * can redeliver them if executor capacity was saturated.
     */
    @Override
    public TieredComplianceOutcome screenTiered(ComplianceScreeningCommand command, String traceparent) {
        Optional<ComplianceResult> existing = repository.findByTransactionId(command.transactionId());
        if (existing.isPresent()) {
            ComplianceResult existingResult = existing.get();
            ComplianceCheckTier existingTier = tieredStrategy.classifyTier(existingResult.getDecision());
            Optional<NonCriticalComplianceOffloadEvent> pending =
                    offloadOutbox.findPendingByTransactionId(command.transactionId());
            if (pending.isPresent()) {
                NonCriticalComplianceOffloadEvent event = pending.get();
                if (dispatchWithOutbox(event)) {
                    return new TieredComplianceOutcome(existingResult, existingTier, true, event.offloadedChecks());
                }
            }
            return new TieredComplianceOutcome(existingResult, existingTier, false, List.of());
        }

        TieredComplianceStrategy.TieredCompliancePlan plan = tieredStrategy.evaluate(command);
        if (plan.nonCriticalChecks().isEmpty()) {
            ComplianceResult saved = repository.save(plan.result());
            return new TieredComplianceOutcome(saved, plan.executionTier(), false, List.of());
        }

        // Validate/build the event before persisting so an invalid traceparent rejects atomically without orphaned state.
        String effectiveTraceparent = resolveNonZeroTraceparent(traceparent);
        ComplianceResult candidate = plan.result();
        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                candidate.getTransactionId(),
                candidate.getCustomerId(),
                plan.executionTier(),
                candidate.getDecision(),
                plan.nonCriticalChecks(),
                effectiveTraceparent
        );
        ComplianceResult saved = repository.save(candidate);
        offloadOutbox.recordPending(event);
        if (dispatchWithOutbox(event)) {
            return new TieredComplianceOutcome(saved, plan.executionTier(), true, plan.nonCriticalChecks());
        }
        return new TieredComplianceOutcome(saved, plan.executionTier(), false, List.of());
    }

    @Override
    public int recoverPendingOffloads(int maxBatch) {
        if (maxBatch <= 0) {
            throw new IllegalArgumentException("maxBatch must be positive");
        }
        int boundedBatch = Math.min(maxBatch, MAX_RECOVERY_BATCH);
        int recovered = 0;
        for (NonCriticalComplianceOffloadEvent event : offloadOutbox.findPending(boundedBatch)) {
            if (dispatchWithOutbox(event)) {
                recovered++;
            }
        }
        return recovered;
    }

    @Override
    public Optional<ComplianceResult> findByTransactionId(String transactionId) {
        return repository.findByTransactionId(transactionId);
    }

    private boolean dispatchWithOutbox(NonCriticalComplianceOffloadEvent event) {
        try {
            offloadPort.offload(event);
            offloadOutbox.markDispatched(event.transactionId());
            return true;
        } catch (RuntimeException ex) {
            LOG.log(Level.WARNING, ex, () ->
                    "Deferred non-critical compliance offload in outbox for retry txId=" + event.transactionId());
            return false;
        }
    }

    private static String resolveNonZeroTraceparent(String traceparent) {
        if (traceparent != null && !traceparent.isBlank()) {
            return traceparent;
        }
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + traceId + "-" + spanId + "-01";
    }

    private static final class BoundedInMemoryOutbox implements NonCriticalComplianceOffloadOutbox {
        private static final int MAX_PENDING = 10_000;
        private final Map<String, NonCriticalComplianceOffloadEvent> entries = new ConcurrentHashMap<>();
        private final Deque<String> order = new ArrayDeque<>();

        @Override
        public synchronized void recordPending(NonCriticalComplianceOffloadEvent event) {
            String txId = event.transactionId();
            if (!entries.containsKey(txId)) {
                while (order.size() >= MAX_PENDING) {
                    String evicted = order.pollFirst();
                    if (evicted != null) {
                        entries.remove(evicted);
                    }
                }
                order.addLast(txId);
            }
            entries.put(txId, event);
        }

        @Override
        public Optional<NonCriticalComplianceOffloadEvent> findPendingByTransactionId(String transactionId) {
            return Optional.ofNullable(entries.get(transactionId));
        }

        @Override
        public synchronized List<NonCriticalComplianceOffloadEvent> findPending(int limit) {
            return order.stream()
                    .map(entries::get)
                    .filter(Objects::nonNull)
                    .limit(limit)
                    .toList();
        }

        @Override
        public synchronized void markDispatched(String transactionId) {
            if (entries.remove(transactionId) != null) {
                order.remove(transactionId);
            }
        }
    }
}
