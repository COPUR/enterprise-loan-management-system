package com.enterprise.openfinance.paymentinitiation.domain.port.out;

import java.math.BigDecimal;

/**
 * Check-and-reserve of debtor funds before an immediate payment is submitted, as one
 * compensable saga step.
 *
 * <p>Both operations are idempotent per {@code reservationReference}: repeating
 * {@link #reserve} for a held reference returns the original outcome and never places a second
 * hold, and {@link #release} is a no-op for an unknown or already released reference. An
 * adapter that cannot reach an authoritative ledger throws
 * {@link com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException}.
 */
public interface FundsReservationPort {
    boolean reserve(String debtorAccountId, BigDecimal amount, String currency, String reservationReference);

    /** Compensation: returns the funds held under the reference. */
    void release(String reservationReference);
}
