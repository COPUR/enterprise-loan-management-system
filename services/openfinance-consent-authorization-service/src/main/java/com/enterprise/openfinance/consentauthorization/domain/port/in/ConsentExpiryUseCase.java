package com.enterprise.openfinance.consentauthorization.domain.port.in;

/**
 * Persists the EXPIRED transition of consents whose expiry has passed, with its ConsentExpired fact (XD-16). Reads
 * never write, so this is how an unattended consent reaches EXPIRED and consumers learn about it.
 */
public interface ConsentExpiryUseCase {

    /**
     * Expires the next due consent, if any, in a transaction of its own: one aggregate and its outbox fact commit
     * together. Safe to call from several instances at once; each due consent is expired exactly once.
     *
     * @return {@code true} when a consent was expired; {@code false} when none is due or every due one is being
     *         changed by another transaction, so a caller repeats until {@code false}
     */
    boolean expireNextDueConsent();
}
