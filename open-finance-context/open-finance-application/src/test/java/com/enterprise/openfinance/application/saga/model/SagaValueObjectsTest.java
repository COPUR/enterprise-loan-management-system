package com.enterprise.openfinance.application.saga.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SagaValueObjectsTest {

    @Test
    @DisplayName("SagaId should be created successfully and provide value")
    void shouldCreateSagaId() {
        String idValue = UUID.randomUUID().toString();
        SagaId sagaId = SagaId.of(idValue);

        assertThat(sagaId).isNotNull();
        assertThat(sagaId.getValue()).isEqualTo(idValue);
    }

    @Test
    @DisplayName("SagaIds with same value should be equal")
    void sagaIdsWithSameValueShouldBeEqual() {
        String idValue = "test-saga-123";
        SagaId id1 = SagaId.of(idValue);
        SagaId id2 = SagaId.of(idValue);

        assertThat(id1).isEqualTo(id2);
        assertThat(id1.hashCode()).isEqualTo(id2.hashCode());
    }

    @Test
    @DisplayName("StepId should be created successfully and provide value")
    void shouldCreateStepId() {
        String stepValue = "step-1";
        StepId stepId = StepId.of(stepValue);

        assertThat(stepId).isNotNull();
        assertThat(stepId.getValue()).isEqualTo(stepValue);
    }

    @Test
    @DisplayName("StepIds with same value should be equal")
    void stepIdsWithSameValueShouldBeEqual() {
        String stepValue = "step-abc";
        StepId id1 = StepId.of(stepValue);
        StepId id2 = StepId.of(stepValue);

        assertThat(id1).isEqualTo(id2);
        assertThat(id1.hashCode()).isEqualTo(id2.hashCode());
    }

    @Test
    @DisplayName("SagaExecutionSummary should be built correctly")
    void shouldBuildSagaExecutionSummary() {
        SagaId sagaId = SagaId.of("summary-saga");
        Instant startedAt = Instant.now().minusSeconds(60);
        Instant completedAt = Instant.now();
        Duration executionTime = Duration.between(startedAt, completedAt);

        SagaExecutionSummary summary = SagaExecutionSummary.builder()
                .sagaId(sagaId)
                .status(SagaStatus.COMPLETED)
                .totalSteps(5)
                .completedSteps(5)
                .failedSteps(0)
                .executionTime(executionTime)
                .hasCompensations(true)
                .startedAt(startedAt)
                .completedAt(completedAt)
                .build();

        assertThat(summary.getSagaId()).isEqualTo(sagaId);
        assertThat(summary.getStatus()).isEqualTo(SagaStatus.COMPLETED);
        assertThat(summary.getTotalSteps()).isEqualTo(5);
        assertThat(summary.getCompletedSteps()).isEqualTo(5);
        assertThat(summary.getFailedSteps()).isZero();
        assertThat(summary.getExecutionTime()).isEqualTo(executionTime);
        assertThat(summary.isHasCompensations()).isTrue();
        assertThat(summary.getStartedAt()).isEqualTo(startedAt);
        assertThat(summary.getCompletedAt()).isEqualTo(completedAt);
    }

    @Test
    @DisplayName("StepExecutionSummary should be built correctly")
    void shouldBuildStepExecutionSummary() {
        StepId stepId = StepId.of("summary-step");
        Instant startedAt = Instant.now().minusSeconds(10);
        Instant completedAt = Instant.now();
        Duration executionTime = Duration.between(startedAt, completedAt);

        StepExecutionSummary summary = StepExecutionSummary.builder()
                .stepId(stepId)
                .stepName("ValidationStep")
                .status(StepStatus.COMPLETED)
                .executionTime(executionTime)
                .hasError(false)
                .hasCompensation(true)
                .startedAt(startedAt)
                .completedAt(completedAt)
                .build();

        assertThat(summary.getStepId()).isEqualTo(stepId);
        assertThat(summary.getStepName()).isEqualTo("ValidationStep");
        assertThat(summary.getStatus()).isEqualTo(StepStatus.COMPLETED);
        assertThat(summary.getExecutionTime()).isEqualTo(executionTime);
        assertThat(summary.isHasError()).isFalse();
        assertThat(summary.isHasCompensation()).isTrue();
        assertThat(summary.getStartedAt()).isEqualTo(startedAt);
        assertThat(summary.getCompletedAt()).isEqualTo(completedAt);
    }
}
