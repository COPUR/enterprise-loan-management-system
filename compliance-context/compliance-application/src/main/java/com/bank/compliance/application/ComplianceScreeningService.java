package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.in.ComplianceScreeningUseCase;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.domain.tier.ComplianceCheckTier;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public class ComplianceScreeningService implements ComplianceScreeningUseCase {
    private static final NonCriticalComplianceOffloadPort NO_OP_OFFLOAD = event -> { };

    private final ComplianceRuleService ruleService;
    private final ComplianceResultRepository repository;
    private final TieredComplianceStrategy tieredStrategy;
    private final NonCriticalComplianceOffloadPort offloadPort;

    public ComplianceScreeningService(ComplianceRuleService ruleService, ComplianceResultRepository repository) {
        this(ruleService, repository, new TieredComplianceStrategy(ruleService), NO_OP_OFFLOAD);
    }

    public ComplianceScreeningService(
            ComplianceRuleService ruleService,
            ComplianceResultRepository repository,
            TieredComplianceStrategy tieredStrategy,
            NonCriticalComplianceOffloadPort offloadPort
    ) {
        this.ruleService = Objects.requireNonNull(ruleService, "ruleService is required");
        this.repository = Objects.requireNonNull(repository, "repository is required");
        this.tieredStrategy = tieredStrategy != null
                ? tieredStrategy
                : new TieredComplianceStrategy(this.ruleService);
        this.offloadPort = offloadPort != null ? offloadPort : NO_OP_OFFLOAD;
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
     */
    public TieredComplianceOutcome screenTiered(ComplianceScreeningCommand command, String traceparent) {
        Optional<ComplianceResult> existing = repository.findByTransactionId(command.transactionId());
        if (existing.isPresent()) {
            ComplianceResult existingResult = existing.get();
            ComplianceCheckTier existingTier = tieredStrategy.classifyTier(existingResult.getDecision());
            return new TieredComplianceOutcome(existingResult, existingTier, false, List.of());
        }

        TieredComplianceStrategy.TieredCompliancePlan plan = tieredStrategy.evaluate(command);
        ComplianceResult saved = repository.save(plan.result());
        if (plan.nonCriticalChecks().isEmpty()) {
            return new TieredComplianceOutcome(saved, plan.executionTier(), false, List.of());
        }

        String effectiveTraceparent = resolveNonZeroTraceparent(traceparent);
        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                saved.getTransactionId(),
                saved.getCustomerId(),
                plan.executionTier(),
                saved.getDecision(),
                plan.nonCriticalChecks(),
                effectiveTraceparent
        );
        offloadPort.offload(event);
        return new TieredComplianceOutcome(saved, plan.executionTier(), true, plan.nonCriticalChecks());
    }

    @Override
    public Optional<ComplianceResult> findByTransactionId(String transactionId) {
        return repository.findByTransactionId(transactionId);
    }

    private static String resolveNonZeroTraceparent(String traceparent) {
        if (traceparent != null && !traceparent.isBlank()) {
            return traceparent;
        }
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + traceId + "-" + spanId + "-01";
    }
}
