package com.enterprise.openfinance.paymentinitiation.domain.exception;

/**
 * No authoritative funds reservation could be made or confirmed. Nothing is persisted, so the
 * TPP may retry with the same idempotency key.
 */
public class FundsReservationUnavailableException extends RuntimeException {

    public FundsReservationUnavailableException(String message) {
        super(message);
    }
}
