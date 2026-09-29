package com.enterprise.openfinance.paymentinitiation.domain.model;

/**
 * What a check-and-reserve call did under its reservation reference. Only {@link #NEW_HOLD} is
 * this caller's own action, so it is the only outcome the caller may compensate: the reference
 * is TPP-scoped and shared by every attempt of one command, and an {@link #EXISTING_HOLD} can
 * belong to a payment that has already committed.
 */
public enum FundsReservationOutcome {

    /** This call placed the hold; its caller releases it if its local transaction fails. */
    NEW_HOLD,

    /** A matching hold already existed under the reference; this call placed nothing. */
    EXISTING_HOLD,

    /** The funds are insufficient; nothing is held. */
    INSUFFICIENT;

    public boolean isHeld() {
        return this != INSUFFICIENT;
    }
}
