package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.application.saga.model.SagaExecution;
import com.enterprise.openfinance.application.saga.model.SagaId;
import com.enterprise.openfinance.application.saga.model.SagaStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SagaOrchestratorIntegrationTest {

    @Mock
    private SagaStateRepository sagaStateRepository;

    @Mock
    private SagaEventPublisher sagaEventPublisher;

    @InjectMocks
    private SagaOrchestrator sagaOrchestrator;

    @BeforeEach
    void setUp() {
        when(sagaStateRepository.saveSagaState(any()))
            .thenAnswer(invocation -> CompletableFuture.completedFuture(invocation.getArgument(0)));
    }

    @Test
    @DisplayName("Should execute complete saga lifecycle successfully")
    void shouldExecuteCompleteSagaLifecycle() throws ExecutionException, InterruptedException {
        // 1. Start Saga
        SagaId sagaId = SagaId.of("integration-saga-1");
        String sagaData = "Test Data";

        CompletableFuture<SagaExecution> startFuture = sagaOrchestrator.startSaga(sagaId, sagaData);
        SagaExecution startedSaga = startFuture.get();

        assertThat(startedSaga).isNotNull();
        assertThat(startedSaga.getSagaId()).isEqualTo(sagaId);
        assertThat(startedSaga.getStatus()).isEqualTo(SagaStatus.STARTED);
        assertThat(startedSaga.getSagaData()).isEqualTo(sagaData);

        // 2. Execute Step 1
        CompletableFuture<String> step1Future = sagaOrchestrator.executeStep(
                startedSaga,
                "ValidateRequest",
                () -> CompletableFuture.completedFuture("Step 1 Result")
        );
        String step1Result = step1Future.get();
        assertThat(step1Result).isEqualTo("Step 1 Result");
        assertThat(startedSaga.getCompletedSteps()).contains("ValidateRequest");

        // 3. Execute Step 2
        CompletableFuture<String> step2Future = sagaOrchestrator.executeStep(
                startedSaga,
                "ProcessData",
                () -> CompletableFuture.completedFuture("Step 2 Result")
        );
        String step2Result = step2Future.get();
        assertThat(step2Result).isEqualTo("Step 2 Result");
        assertThat(startedSaga.getCompletedSteps()).contains("ValidateRequest", "ProcessData");

        // 4. Complete Saga
        CompletableFuture<SagaExecution> completeFuture = sagaOrchestrator.completeSaga(sagaId);
        SagaExecution completedSaga = completeFuture.get();

        assertThat(completedSaga.getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(completedSaga.getCompletedAt()).isNotNull();

        // Mock loadSagaState for the subsequent getSagaExecution call
        when(sagaStateRepository.loadSagaState(sagaId))
            .thenReturn(CompletableFuture.completedFuture(completedSaga));

        // 5. Verify Retrieval
        CompletableFuture<Optional<SagaExecution>> getFuture = sagaOrchestrator.getSagaExecution(sagaId);
        Optional<SagaExecution> retrievedSaga = getFuture.get();

        assertThat(retrievedSaga).isPresent();
        assertThat(retrievedSaga.get().getStatus()).isEqualTo(SagaStatus.COMPLETED);
    }

    @Test
    @DisplayName("Should execute compensations on failure")
    void shouldExecuteCompensations() throws ExecutionException, InterruptedException {
        // 1. Start Saga
        SagaId sagaId = SagaId.of("integration-saga-2");
        
        CompletableFuture<SagaExecution> startFuture = sagaOrchestrator.startSaga(sagaId, "Data");
        SagaExecution saga = startFuture.get();

        // 2. Execute Step 1 (Success) and register compensation
        saga.addCompensation("Step1", () -> {
            // Compensation logic
            saga.addContextData("compensated", true);
        });
        
        sagaOrchestrator.executeStep(saga, "Step1", () -> CompletableFuture.completedFuture("Success")).get();

        // 3. Execute Compensations
        sagaOrchestrator.executeCompensations(sagaId).get();

        // 4. Verify Compensation and Status
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPENSATED);
        
        // Context data was mutated by compensation runnable
        assertThat(saga.getContextData("compensated")).isEqualTo(true);
    }
}
