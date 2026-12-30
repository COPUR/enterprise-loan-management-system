package com.amanahfi.cbdc.journeys.jisrkz.domain.model;

import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;

/**
 * Multi-lead participant governance readiness state for the CBUAE–NBK Jisr Kazakhstan corridor
 * (22 Dec 2026 agreement signed; public technical API specification & multi-lead governance rules upcoming).
 */
public enum CbdcJisrLeadGovernanceStatus {
    /** Default upcoming posture: 22 Dec 2026 NBK lead-participant agreement signed; public API spec not yet ratified. */
    AGREEMENT_SIGNED_SPEC_PENDING(false),
    /** Bilateral CBUAE–NBK sandbox specification ratified for dry-run / pilot execution. */
    SANDBOX_RATIFIED_ACTIVE(true),
    /** Full unified Jisr multi-lead governance framework ratified for live mTLS execution (post-Gate-B). */
    PRODUCTION_LIVE_APPROVED(true),
    /** Emergency central-bank monetary sovereignty circuit breaker or corridor suspension. */
    SUSPENDED_CIRCUIT_BREAKER(false);

    private final boolean settlementPermitted;

    CbdcJisrLeadGovernanceStatus(boolean settlementPermitted) {
        this.settlementPermitted = settlementPermitted;
    }

    public boolean isSettlementPermitted() {
        return settlementPermitted;
    }

    public void assertSettlementPermitted() throws CbdcJisrKazakhstanBusinessException {
        if (this == AGREEMENT_SIGNED_SPEC_PENDING) {
            throw new CbdcJisrKazakhstanBusinessException(
                    503,
                    "jisr_kz_governance_spec_pending",
                    "Jisr Kazakhstan (NBK lead participant) corridor technical API specification and multi-lead governance rules are pending ratification"
            );
        }
        if (!settlementPermitted) {
            throw new CbdcJisrKazakhstanBusinessException(
                    503,
                    "jisr_kz_corridor_suspended",
                    "Jisr Kazakhstan (NBK lead participant) corridor is suspended by governance circuit breaker"
            );
        }
    }
}
