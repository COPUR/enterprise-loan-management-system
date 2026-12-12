package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.tier.ComplianceCheckTier;

import java.util.List;
import java.util.Objects;

/**
 * Application outcome for tiered compliance screening, capturing synchronous decision
 * and whether non-critical checks were offloaded asynchronously.
 */
public record TieredComplianceOutcome(
        ComplianceResult result,
        ComplianceCheckTier executionTier,
        boolean asyncOffloaded,
        List<String> offloadedChecks
) {
    public TieredComplianceOutcome {
        Objects.requireNonNull(result, "result is required");
        Objects.requireNonNull(executionTier, "executionTier is required");
        offloadedChecks = List.copyOf(Objects.requireNonNull(offloadedChecks, "offloadedChecks is required"));
    }
}
