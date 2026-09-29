package com.enterprise.openfinance.paymentinitiation.infrastructure.persistence;

import com.enterprise.openfinance.paymentinitiation.domain.exception.IdempotencyConflictException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Translates a violation of the permanent UNIQUE (tpp_id, idempotency_key) on
 * {@code open_finance.payment_transaction} into the idempotency conflict the API maps to 409.
 * Any other integrity violation is returned unchanged.
 */
final class IdempotencyBindingConflict {

    static final String CONSTRAINT = "payment_transaction_tpp_id_idempotency_key_key";
    private static final int MAX_CAUSE_DEPTH = 16;

    private IdempotencyBindingConflict() {
    }

    static RuntimeException translate(DataIntegrityViolationException exception) {
        if (violatesBinding(exception)) {
            return new IdempotencyConflictException(exception);
        }
        return exception;
    }

    private static boolean violatesBinding(Throwable exception) {
        Throwable cause = exception;
        for (int depth = 0; cause != null && depth < MAX_CAUSE_DEPTH; depth++) {
            String message = cause.getMessage();
            if (message != null && message.contains(CONSTRAINT)) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
