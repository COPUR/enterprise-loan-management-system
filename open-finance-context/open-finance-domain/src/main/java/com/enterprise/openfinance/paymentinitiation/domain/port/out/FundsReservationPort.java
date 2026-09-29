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
 *
 * <p>Compensation limits (guardrails 2.D: idempotent saga steps with timeout handling). The caller
 * releases a {@link FundsReservationOutcome#NEW_HOLD} only when a later step of the same attempt
 * throws before its local transaction commits. It cannot compensate a process crash after the hold
 * was placed, nor a failure of the commit itself: a commit whose outcome is unknown may have been
 * durable, and releasing its hold would allow a double spend. Every authoritative adapter (the
 * future core-banking anti-corruption layer) MUST therefore:
 * <ul>
 *     <li>place each hold with a bounded auto-expiry on the ledger side, so an orphaned hold is
 *     returned without a caller; and</li>
 *     <li>support lookup of a hold by {@code reservationReference}, so a hold can be reconciled
 *     against payment_transaction.</li>
 * </ul>
 * Hold reconciliation is a new control that the core-banking story must specify; it is not part of
 * the outbox, inbox and DLT reconciliation of HLD 21.4. The in-memory simulator is sandbox-only and
 * its holds end with the JVM; production runs the unavailable adapter until that story lands.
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
