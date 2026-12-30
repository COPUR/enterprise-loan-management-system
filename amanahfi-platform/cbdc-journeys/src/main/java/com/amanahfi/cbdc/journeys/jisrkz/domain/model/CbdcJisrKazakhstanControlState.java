package com.amanahfi.cbdc.journeys.jisrkz.domain.model;

import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;

/**
 * Explicit BIAN Payment Execution Control Record states for Jisr Kazakhstan (NBK lead participant) settlements.
 * Allowed transitions:
 * - INITIATED -> BOOKED
 * - INITIATED -> REVERSED (compliance rejection before booking)
 * - BOOKED -> SETTLED
 * - BOOKED -> REVERSED (corridor/gateway failure compensation)
 * - SETTLED -> REVERSED (post-settlement reversal compensation)
 * Direct jumps (e.g., INITIATED -> SETTLED) are prohibited.
 */
public enum CbdcJisrKazakhstanControlState {
    INITIATED,
    BOOKED,
    SETTLED,
    REVERSED;

    public boolean canTransitionTo(CbdcJisrKazakhstanControlState target) {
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

    public void assertTransitionTo(CbdcJisrKazakhstanControlState target)
            throws CbdcJisrKazakhstanBusinessException {
        if (!canTransitionTo(target)) {
            throw new CbdcJisrKazakhstanBusinessException(
                    409,
                    "jisr_kz_illegal_state_transition",
                    "Illegal BIAN Control Record state transition from " + this + " to " + target
            );
        }
    }
}
