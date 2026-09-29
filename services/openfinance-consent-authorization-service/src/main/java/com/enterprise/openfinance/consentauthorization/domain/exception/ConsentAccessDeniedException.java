package com.enterprise.openfinance.consentauthorization.domain.exception;

/**
 * The requester may see the consent (or the request names no single consent) but may not perform the operation.
 * <p>
 * The message never carries identifiers. This deliberately does not extend {@link IllegalStateException}: the
 * authorize use case keeps state transitions on {@code IllegalStateException} (no rollback), whereas a denied
 * request must roll back and change nothing.
 */
public class ConsentAccessDeniedException extends RuntimeException {

    public ConsentAccessDeniedException() {
        super("Access to the consent is not permitted");
    }
}
