package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;

public class SagaNotFoundException extends RuntimeException {
    public SagaNotFoundException(SagaId sagaId) {
        super(String.format("Saga not found: %s", sagaId.getValue()));
    }
}
