package com.enterprise.openfinance.paymentinitiation.domain.exception;

/**
 * The (tpp_id, idempotency_key) binding already belongs to another request or payment, so this
 * request is refused (409) and nothing it did is kept (XD-11). The message never names the key.
 *
 * <p>It extends {@link RuntimeException}, NOT {@link IllegalStateException}: Spring's persistence
 * exception translation turns an {@code IllegalStateException} thrown from a repository adapter
 * into {@code InvalidDataAccessApiUsageException}, which would surface as a 500.
 */
public class IdempotencyConflictException extends RuntimeException {

    public static final String MESSAGE = "Idempotency conflict";

    public IdempotencyConflictException() {
        super(MESSAGE);
    }

    public IdempotencyConflictException(Throwable cause) {
        super(MESSAGE, cause);
    }
}
