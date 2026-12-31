package com.amanahfi.cbdc.journeys.rtgs.domain.model;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;

/**
 * Explicit BIAN Payment Execution / Liquidity Management Control Record state model for CBUAE Montran RTGS operations.
 */
public enum CbdcRtgsControlState {
    INITIATED,
    BOOKED,
    SETTLED,
    REVERSED;

    public boolean canTransitionTo(CbdcRtgsControlState target) {
        if (target == null || target == this) {
            return false;
        }
        return switch (this) {
            case INITIATED -> target == BOOKED || target == REVERSED;
            case BOOKED -> target == SETTLED || target == REVERSED;
            case SETTLED -> target == REVERSED;
            case REVERSED -> false;
        };
    }

    public void assertTransitionTo(CbdcRtgsControlState target) throws CbdcRtgsBusinessException {
        if (!canTransitionTo(target)) {
            throw new CbdcRtgsBusinessException(
                    409,
                    "rtgs_illegal_state_transition",
                    "Illegal BIAN Control Record state transition on Montran RTGS rail: " + this + " -> " + target
            );
        }
    }
}
