package com.bank.compliance.domain.tier;

/**
 * Execution tier assigned by {@link com.bank.compliance.domain.service.TieredComplianceStrategy}
 * to balance inline regulatory safety against asynchronous throughput offload.
 */
public enum ComplianceCheckTier {
    CRITICAL_SYNCHRONOUS,
    ELEVATED_SYNCHRONOUS,
    ASYNC_OFFLOAD
}
