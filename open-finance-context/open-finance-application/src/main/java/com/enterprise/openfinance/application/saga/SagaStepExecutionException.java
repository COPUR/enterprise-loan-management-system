package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.StepId;

public class SagaStepExecutionException extends RuntimeException {
    public SagaStepExecutionException(String message, StepId stepId, Throwable cause) {
        super(String.format("Failed to execute step [%s]: %s", stepId.getValue(), message), cause);
    }
}
