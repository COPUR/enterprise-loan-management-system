package com.enterprise.openfinance.paymentinitiation.domain.port.out;

import com.enterprise.openfinance.paymentinitiation.domain.model.FundsReservationOutcome;

import java.math.BigDecimal;

/**
 * Check-and-reserve of debtor funds before an immediate payment is submitted, as one
 * compensable saga step.
 *
 * <p>Both operations are idempotent per {@code reservationReference}: repeating
 * {@link #reserve} for a held reference reports {@link FundsReservationOutcome#EXISTING_HOLD} and
 * never places a second hold, and {@link #release} is a no-op for an unknown or already released
 * reference. {@code reserve} is atomic: when it throws, it has placed no new hold. An adapter
 * that cannot reach an authoritative ledger throws
 * {@link com.enterprise.openfinance.paymentinitiation.domain.exception.FundsReservationUnavailableException};
 * one whose ledger outcome is unknown resolves it before returning or leaves it to
 * reconciliation, because its caller never releases a hold it was not told it created.
 */
public interface FundsReservationPort {
    FundsReservationOutcome reserve(String debtorAccountId, BigDecimal amount, String currency, String reservationReference);

    /**
     * Compensation: returns the funds held under the reference.
     *
     * @return {@code true} if a hold was released, {@code false} if there was none to release
     */
    boolean release(String reservationReference);
}
