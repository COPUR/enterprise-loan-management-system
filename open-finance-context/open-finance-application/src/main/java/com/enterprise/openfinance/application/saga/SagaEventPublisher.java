package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaId;
import com.enterprise.openfinance.application.saga.model.StepId;
import java.time.Duration;

/**
 * Outbound port for publishing domain and integration events related to the Saga lifecycle.
 */
public interface SagaEventPublisher {
    void publishSagaStarted(SagaId sagaId, String dataType);
    void publishStepCompleted(SagaId sagaId, String stepName, StepId stepId);
    void publishStepFailed(SagaId sagaId, String stepName, StepId stepId, Throwable throwable);
    void publishSagaCompensated(SagaId sagaId, CompensationResult result);
    void publishSagaCompleted(SagaId sagaId, Duration executionTime);
    void publishSagaAborted(SagaId sagaId, String reason);
}
