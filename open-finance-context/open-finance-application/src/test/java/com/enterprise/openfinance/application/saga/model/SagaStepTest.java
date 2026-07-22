package com.enterprise.openfinance.application.saga.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SagaStepTest {

    @Test
    @DisplayName("Should create step and verify basic properties")
    void shouldCreateStep() {
        StepId stepId = StepId.of("step-1");
        Instant startTime = Instant.now();
        
        SagaStep step = SagaStep.builder()
                .stepId(stepId)
                .stepName("Validation")
                .status(StepStatus.EXECUTING)
                .startedAt(startTime)
                .metadata(Map.of("key", "value"))
                .build();

        assertThat(step.getStepId()).isEqualTo(stepId);
        assertThat(step.getStepName()).isEqualTo("Validation");
        assertThat(step.getStatus()).isEqualTo(StepStatus.EXECUTING);
        assertThat(step.getStartedAt()).isEqualTo(startTime);
        assertThat(step.getMetadata()).containsEntry("key", "value");
        assertThat(step.isTerminal()).isFalse();
        assertThat(step.isSuccessful()).isFalse();
        assertThat(step.isFailed()).isFalse();
    }

    @Test
    @DisplayName("Should correctly identify terminal states")
    void shouldIdentifyTerminalStates() {
        StepId stepId = StepId.of("step-1");
        
        SagaStep completedStep = SagaStep.builder().stepId(stepId).status(StepStatus.COMPLETED).startedAt(Instant.now()).build();
        SagaStep failedStep = SagaStep.builder().stepId(stepId).status(StepStatus.FAILED).startedAt(Instant.now()).build();
        SagaStep compensatedStep = SagaStep.builder().stepId(stepId).status(StepStatus.COMPENSATED).startedAt(Instant.now()).build();
        SagaStep executingStep = SagaStep.builder().stepId(stepId).status(StepStatus.EXECUTING).startedAt(Instant.now()).build();

        assertThat(completedStep.isTerminal()).isTrue();
        assertThat(completedStep.isSuccessful()).isTrue();
        
        assertThat(failedStep.isTerminal()).isTrue();
        assertThat(failedStep.isFailed()).isTrue();
        
        assertThat(compensatedStep.isTerminal()).isTrue();
        
        assertThat(executingStep.isTerminal()).isFalse();
    }

    @Test
    @DisplayName("Should calculate execution time correctly")
    void shouldCalculateExecutionTime() throws InterruptedException {
        Instant start = Instant.now().minusSeconds(5);
        Instant end = Instant.now();
        
        SagaStep step = SagaStep.builder()
                .stepId(StepId.of("step-1"))
                .startedAt(start)
                .completedAt(end)
                .build();

        Duration executionTime = step.getExecutionTime();
        assertThat(executionTime).isCloseTo(Duration.ofSeconds(5), Duration.ofMillis(100));
    }

    @Test
    @DisplayName("Should mark step as compensated")
    void shouldMarkCompensated() {
        SagaStep step = SagaStep.builder()
                .stepId(StepId.of("step-1"))
                .status(StepStatus.COMPLETED)
                .startedAt(Instant.now())
                .build();

        step.markCompensated();

        assertThat(step.getStatus()).isEqualTo(StepStatus.COMPENSATED);
        assertThat(step.getCompensatedAt()).isNotNull();
    }

    @Test
    @DisplayName("Should mark compensation failed")
    void shouldMarkCompensationFailed() {
        SagaStep step = SagaStep.builder()
                .stepId(StepId.of("step-1"))
                .status(StepStatus.COMPLETED)
                .startedAt(Instant.now())
                .build();

        step.markCompensationFailed("Database timeout");

        assertThat(step.getCompensationError()).isEqualTo("Database timeout");
    }

    @Test
    @DisplayName("Should generate correct summary")
    void shouldGenerateSummary() {
        StepId stepId = StepId.of("step-1");
        Instant start = Instant.now();
        Instant end = start.plusSeconds(2);
        
        SagaStep step = SagaStep.builder()
                .stepId(stepId)
                .stepName("TestStep")
                .status(StepStatus.COMPLETED)
                .startedAt(start)
                .completedAt(end)
                .hasCompensation(true)
                .build();

        StepExecutionSummary summary = step.getSummary();

        assertThat(summary.getStepId()).isEqualTo(stepId);
        assertThat(summary.getStepName()).isEqualTo("TestStep");
        assertThat(summary.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(summary.isHasCompensation()).isTrue();
        assertThat(summary.getStartedAt()).isEqualTo(start);
        assertThat(summary.getCompletedAt()).isEqualTo(end);
        assertThat(summary.getExecutionTime()).isGreaterThan(Duration.ZERO);
    }
}
