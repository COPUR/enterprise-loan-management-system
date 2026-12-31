package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;

import java.util.List;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AsyncNonCriticalComplianceOffloadAdapterTest {

    @Test
    void shouldPublishNonCriticalComplianceEventOnceOnConfiguredExecutorWithoutSpringAsyncProxy() throws Exception {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Executor directExecutor = Runnable::run;
        AsyncNonCriticalComplianceOffloadAdapter adapter =
                new AsyncNonCriticalComplianceOffloadAdapter(publisher, directExecutor);

        assertThat(AsyncNonCriticalComplianceOffloadAdapter.class
                .getMethod("offload", NonCriticalComplianceOffloadEvent.class)
                .isAnnotationPresent(Async.class)).isFalse();

        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                "TX-ASYNC-1",
                "CUST-10",
                ComplianceCheckTier.ASYNC_OFFLOAD,
                ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );

        adapter.offload(event);

        verify(publisher).publishEvent(event);
    }

    @Test
    void shouldLogAndSwallowPublishFailureInsideAsyncFutureWithoutCrashingCaller() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        doThrow(new IllegalStateException("broker down")).when(publisher).publishEvent(org.mockito.ArgumentMatchers.any());
        AsyncNonCriticalComplianceOffloadAdapter adapter =
                new AsyncNonCriticalComplianceOffloadAdapter(publisher, Runnable::run);

        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                "TX-ASYNC-ERR",
                "CUST-11",
                ComplianceCheckTier.ASYNC_OFFLOAD,
                ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );

        assertThatCode(() -> adapter.offload(event)).doesNotThrowAnyException();
        verify(publisher).publishEvent(event);
    }

    @Test
    void shouldPropagateExecutorRejectionSoCallerOutboxKeepsEventPendingForRecovery() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Executor fullExecutor = task -> {
            throw new java.util.concurrent.RejectedExecutionException("queue full");
        };
        AsyncNonCriticalComplianceOffloadAdapter adapter =
                new AsyncNonCriticalComplianceOffloadAdapter(publisher, fullExecutor);

        NonCriticalComplianceOffloadEvent event = NonCriticalComplianceOffloadEvent.of(
                "TX-ASYNC-FULL",
                "CUST-12",
                ComplianceCheckTier.ASYNC_OFFLOAD,
                ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        );

        assertThatThrownBy(() -> adapter.offload(event))
                .isInstanceOf(java.util.concurrent.RejectedExecutionException.class);
    }
}
