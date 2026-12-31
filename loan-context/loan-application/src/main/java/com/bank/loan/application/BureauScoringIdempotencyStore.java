package com.bank.loan.application;

import com.bank.loan.application.dto.BureauScoreResponse;

/**
 * Port interface for atomic, durable LN-10 bureau scoring idempotency reservations.
 */
public interface BureauScoringIdempotencyStore {

    /**
     * Atomically acquire an idempotency reservation or return a completed replay response.
     *
     * @throws IllegalStateException if the key is in-flight or bound to a conflicting scoring request
     */
    Reservation acquire(String scopedKey, String fingerprint);

    /**
     * Persist completion of a reserved bureau scoring key.
     */
    void complete(String scopedKey, String fingerprint, BureauScoreResponse response);

    /**
     * Release an in-flight reservation when scoring fails before completion.
     */
    void release(String scopedKey, String fingerprint);

    /**
     * Evict an in-memory reservation when the surrounding database transaction rolls back.
     */
    default void releaseRolledBack(String scopedKey, String fingerprint) {
        release(scopedKey, fingerprint);
    }

    record Reservation(boolean replay, BureauScoreResponse response) {
        public static Reservation acquired() {
            return new Reservation(false, null);
        }

        public static Reservation replayOf(BureauScoreResponse response) {
            return new Reservation(true, response);
        }
    }
}
