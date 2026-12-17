package com.bank.loan.application;

import com.bank.loan.application.dto.LoanResponse;

/**
 * Port interface for atomic, durable checkout loan idempotency reservations.
 */
public interface CheckoutIdempotencyStore {

    /**
     * Atomically acquire an idempotency reservation or return a completed replay response.
     *
     * @throws IllegalStateException if the key is in-flight or already completed with a conflicting payload
     */
    Reservation acquire(String scopedKey, String fingerprint);

    /**
     * Record successful completion of a reserved idempotency key.
     */
    void complete(String scopedKey, String fingerprint, LoanResponse response);

    /**
     * Release an in-flight reservation when origination fails before persistence.
     */
    void release(String scopedKey, String fingerprint);

    /**
     * Release an in-memory reservation if the surrounding transaction rolls back after completion.
     */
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
