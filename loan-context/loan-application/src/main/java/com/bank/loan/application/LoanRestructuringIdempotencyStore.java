package com.bank.loan.application;

import com.bank.loan.application.dto.LoanResponse;

/**
 * Application port for atomic, scoped idempotency coordination on LN-14 loan restructuring.
 */
public interface LoanRestructuringIdempotencyStore {

    Reservation acquire(String scopedKey, String fingerprint);

    void complete(String scopedKey, String fingerprint, LoanResponse response);

    void release(String scopedKey, String fingerprint);

    default void releaseRolledBack(String scopedKey, String fingerprint) {
        release(scopedKey, fingerprint);
    }

    record Reservation(boolean replay, LoanResponse response) {
        public static Reservation acquired() {
            return new Reservation(false, null);
        }

        public static Reservation replayOf(LoanResponse response) {
            return new Reservation(true, response);
        }
    }
}
