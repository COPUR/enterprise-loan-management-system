package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaExecution;
import com.enterprise.openfinance.application.saga.model.SagaId;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Outbound port for managing the persistence of Saga execution state.
 */
public interface SagaStateRepository {
    CompletableFuture<SagaExecution> saveSagaState(SagaExecution sagaExecution);
    CompletableFuture<SagaExecution> loadSagaState(SagaId sagaId);
    CompletableFuture<List<SagaExecution>> findInterruptedSagas();
}
