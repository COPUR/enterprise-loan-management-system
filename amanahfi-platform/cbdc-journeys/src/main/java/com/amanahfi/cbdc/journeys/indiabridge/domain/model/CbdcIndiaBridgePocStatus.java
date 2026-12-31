package com.amanahfi.cbdc.journeys.indiabridge.domain.model;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;

/**
 * Roadmap & governance readiness status for the CBUAE-RBI bilateral CBDC bridge proof of concept with India.
 */
public enum CbdcIndiaBridgePocStatus {
    ANNOUNCED_POC_SPEC_PENDING,
    POC_SIMULATION_ACTIVE,
    SUSPENDED_CIRCUIT_BREAKER;

    public boolean isSimulationPermitted() {
        return this == POC_SIMULATION_ACTIVE;
    }

    public void assertSimulationPermitted() throws CbdcIndiaBridgeBusinessException {
        if (this == ANNOUNCED_POC_SPEC_PENDING) {
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_poc_not_active",
                    "UAE-India bilateral CBDC bridge PoC (CBUAE-RBI) is announced with technical specification pending; failing closed"
            );
        }
        if (this == SUSPENDED_CIRCUIT_BREAKER) {
            throw new CbdcIndiaBridgeBusinessException(
                    503,
                    "india_bridge_corridor_suspended",
                    "UAE-India bilateral CBDC bridge PoC corridor is suspended by circuit breaker; failing closed"
            );
        }
    }
}
