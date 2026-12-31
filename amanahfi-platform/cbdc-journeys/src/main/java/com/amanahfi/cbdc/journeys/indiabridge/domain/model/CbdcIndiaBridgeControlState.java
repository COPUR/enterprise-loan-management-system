package com.amanahfi.cbdc.journeys.indiabridge.domain.model;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;

/**
 * Explicit BIAN Payment Execution Control Record state model for UAE-India bilateral CBDC bridge PoC settlements.
 */
public enum CbdcIndiaBridgeControlState {
    INITIATED,
    BOOKED,
    SETTLED,
    REVERSED;

    public boolean canTransitionTo(CbdcIndiaBridgeControlState target) {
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

    public void assertTransitionTo(CbdcIndiaBridgeControlState target)
            throws CbdcIndiaBridgeBusinessException {
        if (!canTransitionTo(target)) {
            throw new CbdcIndiaBridgeBusinessException(
                    409,
                    "india_bridge_illegal_state_transition",
                    "Illegal BIAN Control Record state transition on UAE-India CBDC bridge: " + this + " -> " + target
            );
        }
    }
}
