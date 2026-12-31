package com.bank.compliance.domain.port.out;

import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;

/**
 * Outbound port that offloads non-critical compliance enrichment and audit checks asynchronously.
 */
@FunctionalInterface
public interface NonCriticalComplianceOffloadPort {
    void offload(NonCriticalComplianceOffloadEvent event);
}
