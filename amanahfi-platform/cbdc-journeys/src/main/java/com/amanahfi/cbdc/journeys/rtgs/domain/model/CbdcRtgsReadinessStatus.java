package com.amanahfi.cbdc.journeys.rtgs.domain.model;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;

/**
 * Governance readiness status for CBUAE's next-generation Montran RTGS platform integration (agreement signed 17 Dec 2026).
 */
public enum CbdcRtgsReadinessStatus {
    AGREEMENT_SIGNED_SPEC_PENDING,
    SANDBOX_READINESS_ACTIVE,
    PRODUCTION_LIVE_APPROVED,
    SUSPENDED_CIRCUIT_BREAKER;

    public boolean isOperationPermitted() {
        return this == SANDBOX_READINESS_ACTIVE || this == PRODUCTION_LIVE_APPROVED;
    }

    public void assertOperationPermitted() throws CbdcRtgsBusinessException {
        if (this == AGREEMENT_SIGNED_SPEC_PENDING) {
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_spec_pending",
                    "CBUAE Montran next-generation RTGS technical specification is pending publication; failing closed"
            );
        }
        if (this == SUSPENDED_CIRCUIT_BREAKER) {
            throw new CbdcRtgsBusinessException(
                    503,
                    "rtgs_montran_suspended",
                    "CBUAE Montran RTGS rail is suspended by circuit breaker; failing closed"
            );
        }
    }
}
