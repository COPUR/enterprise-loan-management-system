package com.enterprise.openfinance.application.saga.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SagaExecutionTest {

    @Test
    @DisplayName("Should create SagaExecution and verify initial state")
    void shouldCreateSagaExecution() {
        SagaId sagaId = SagaId.of("saga-1");
        Instant startTime = Instant.now();
        Object sagaData = new Object();

        SagaExecution saga = SagaExecution.builder()
                .sagaId(sagaId)
                .status(SagaStatus.EXECUTING)
                .startedAt(startTime)
                .sagaData(sagaData)
                .steps(new ArrayList<>())
                .build();

        assertThat(saga.getSagaId()).isEqualTo(sagaId);
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.EXECUTING);
        assertThat(saga.getStartedAt()).isEqualTo(startTime);
        assertThat(saga.getSagaData()).isEqualTo(sagaData);
        assertThat(saga.getSteps()).isEmpty();
        assertThat(saga.getCompensations()).isEmpty();
        assertThat(saga.getContextData()).isEmpty();
        assertThat(saga.isTerminal()).isFalse();
    }

    @Test
    @DisplayName("Should add steps and update correctly")
    void shouldAddAndCompleteSteps() {
        SagaExecution saga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-1"))
                .status(SagaStatus.EXECUTING)
                .startedAt(Instant.now())
                .sagaData(new Object())
                .steps(new ArrayList<>())
                .build();

        SagaStep step1 = SagaStep.builder()
                .stepId(StepId.of("step-1"))
                .stepName("ValidationStep")
                .status(StepStatus.EXECUTING)
                .startedAt(Instant.now())
                .build();

        SagaStep step2 = SagaStep.builder()
                .stepId(StepId.of("step-2"))
                .stepName("ProcessingStep")
                .status(StepStatus.EXECUTING)
                .startedAt(Instant.now())
                .build();

        saga.addStep(step1);
        saga.addStep(step2);

        assertThat(saga.getSteps()).hasSize(2);

        saga.markStepCompleted("ValidationStep");

        assertThat(saga.getCompletedSteps()).containsExactly("ValidationStep");
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.EXECUTING); // not all complete yet

        saga.markStepCompleted("ProcessingStep");

        assertThat(saga.getCompletedSteps()).containsExactly("ValidationStep", "ProcessingStep");
        assertThat(saga.getStatus()).isEqualTo(SagaStatus.COMPLETED); // all complete
        assertThat(saga.getCompletedAt()).isNotNull();
        assertThat(saga.isTerminal()).isTrue();
    }

    @Test
    @DisplayName("Should manage context data")
    void shouldManageContextData() {
        SagaExecution saga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-1"))
                .startedAt(Instant.now())
                .sagaData(new Object())
                .build();

        saga.addContextData("userId", "12345");
        saga.addContextData("amount", 500.0);

        assertThat(saga.getContextData("userId")).isEqualTo("12345");
        assertThat(saga.getContextData("amount")).isEqualTo(500.0);
        assertThat(saga.getContextData("nonExistent")).isNull();
    }

    @Test
    @DisplayName("Should add and verify compensations")
    void shouldAddAndVerifyCompensations() {
        SagaExecution saga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-1"))
                .status(SagaStatus.EXECUTING)
                .startedAt(Instant.now())
                .sagaData(new Object())
                .build();

        Runnable comp1 = () -> {};
        Runnable comp2 = () -> {};

        saga.addCompensation("Step1", comp1);
        saga.addCompensation("Step2", comp2);

        assertThat(saga.getCompensations()).hasSize(2);
        assertThat(saga.canBeCompensated()).isTrue();
        
        List<String> compKeys = new ArrayList<>(saga.getCompensations().keySet());
        assertThat(compKeys).containsExactly("Step1", "Step2");
    }

    @Test
    @DisplayName("Should not be able to compensate if terminal or empty")
    void shouldCheckCompensationEligibility() {
        SagaExecution completedSaga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-1"))
                .status(SagaStatus.COMPLETED)
                .startedAt(Instant.now())
                .sagaData(new Object())
                .build();
        
        completedSaga.addCompensation("Step1", () -> {});
        assertThat(completedSaga.canBeCompensated()).isFalse();

        SagaExecution noCompensationsSaga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-2"))
                .status(SagaStatus.EXECUTING)
                .startedAt(Instant.now())
                .sagaData(new Object())
                .build();
        
        assertThat(noCompensationsSaga.canBeCompensated()).isFalse();
    }

    @Test
    @DisplayName("Should generate correct saga execution summary")
    void shouldGenerateSummary() {
        Instant startTime = Instant.now().minusSeconds(10);
        SagaExecution saga = SagaExecution.builder()
                .sagaId(SagaId.of("saga-1"))
                .status(SagaStatus.EXECUTING)
                .startedAt(startTime)
                .sagaData(new Object())
                .steps(new ArrayList<>())
                .build();

        saga.addStep(SagaStep.builder().stepId(StepId.of("s1")).stepName("S1").status(StepStatus.COMPLETED).startedAt(startTime).build());
        saga.addStep(SagaStep.builder().stepId(StepId.of("s2")).stepName("S2").status(StepStatus.FAILED).startedAt(startTime).build());
        saga.addCompensation("S1", () -> {});

        SagaExecutionSummary summary = saga.getSummary();

        assertThat(summary.getSagaId()).isEqualTo(SagaId.of("saga-1"));
        assertThat(summary.getStatus()).isEqualTo(SagaStatus.EXECUTING);
        assertThat(summary.getTotalSteps()).isEqualTo(2);
        assertThat(summary.getCompletedSteps()).isEqualTo(1);
        assertThat(summary.getFailedSteps()).isEqualTo(1);
        assertThat(summary.isHasCompensations()).isTrue();
        assertThat(summary.getExecutionTime()).isGreaterThan(Duration.ZERO);
    }
}
