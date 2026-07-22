package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;

public class SagaStartException extends RuntimeException {
    public SagaStartException(SagaId sagaId, String message, Throwable cause) {
        super(String.format("Failed to start saga [%s]: %s", sagaId.getValue(), message), cause);
    }
}
