package com.amanahfi.cbdc.journeys.timeout.domain.model;

import com.amanahfi.cbdc.journeys.timeout.domain.exception.CbdcTimeoutSweepBusinessException;

/**
 * Explicit BIAN Control Record states for CBDC escrow settlement timeout sweep-back and reconciliation.
 * Allowed transitions:
 * - INITIATED -> BOOKED
 * - INITIATED -> REVERSED
 * - BOOKED -> SETTLED
 * - BOOKED -> REVERSED (timeout sweep-back compensation)
 * - SETTLED -> REVERSED
 */
public enum CbdcEscrowSettlementState {
    INITIATED,
    BOOKED,
    SETTLED,
    REVERSED;

    public boolean canTransitionTo(CbdcEscrowSettlementState target) {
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

    public void assertTransitionTo(CbdcEscrowSettlementState target)
            throws CbdcTimeoutSweepBusinessException {
        if (!canTransitionTo(target)) {
            throw new CbdcTimeoutSweepBusinessException(
                    409,
                    "escrow_illegal_state_transition",
                    "Illegal BIAN Control Record state transition from " + this + " to " + target
            );
        }
    }
}
