package com.bank.compliance.domain.service;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.tier.ComplianceCheckTier;

import java.util.List;
import java.util.Objects;

/**
 * Evaluates critical compliance controls synchronously and assigns non-critical
 * follow-up checks for asynchronous execution.
 */
public class TieredComplianceStrategy {

    private static final List<String> PASS_OFFLOADED_CHECKS = List.of(
            "REGULATORY_BEHAVIORAL_ANALYTICS",
            "PEP_PERIODIC_ENRICHMENT_AUDIT"
    );

    private static final List<String> ELEVATED_OFFLOADED_CHECKS = List.of(
            "PEP_PERIODIC_ENRICHMENT_AUDIT",
            "ENHANCED_DUE_DILIGENCE_REPORT"
    );

    private final ComplianceRuleService ruleService;

    public TieredComplianceStrategy(ComplianceRuleService ruleService) {
        this.ruleService = Objects.requireNonNull(ruleService, "ruleService is required");
    }

    public TieredCompliancePlan evaluate(ComplianceScreeningCommand command) {
        ComplianceResult result = ruleService.screen(command);
        ComplianceCheckTier tier = classifyTier(result.getDecision());
        List<String> asyncChecks = switch (tier) {
            case CRITICAL_SYNCHRONOUS -> List.of();
            case ELEVATED_SYNCHRONOUS -> ELEVATED_OFFLOADED_CHECKS;
            case ASYNC_OFFLOAD -> PASS_OFFLOADED_CHECKS;
        };
        return new TieredCompliancePlan(result, tier, asyncChecks);
    }

    public ComplianceCheckTier classifyTier(ComplianceDecision decision) {
        return switch (Objects.requireNonNull(decision, "decision is required")) {
            case FAIL -> ComplianceCheckTier.CRITICAL_SYNCHRONOUS;
            case REVIEW -> ComplianceCheckTier.ELEVATED_SYNCHRONOUS;
            case PASS -> ComplianceCheckTier.ASYNC_OFFLOAD;
        };
    }

    public record TieredCompliancePlan(
            ComplianceResult result,
            ComplianceCheckTier executionTier,
            List<String> nonCriticalChecks
    ) {
        public TieredCompliancePlan {
            Objects.requireNonNull(result, "result is required");
            Objects.requireNonNull(executionTier, "executionTier is required");
            nonCriticalChecks = List.copyOf(Objects.requireNonNull(nonCriticalChecks, "nonCriticalChecks is required"));
        }
    }
}
