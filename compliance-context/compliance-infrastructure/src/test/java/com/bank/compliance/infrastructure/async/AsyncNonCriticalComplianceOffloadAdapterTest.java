package com.bank.compliance.infrastructure.async;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.concurrent.Executor;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AsyncNonCriticalComplianceOffloadAdapterTest {

    @Test
    void shouldPublishNonCriticalComplianceEventOnConfiguredExecutor() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        Executor directExecutor = Runnable::run;
        AsyncNonCriticalComplianceOffloadAdapter adapter =
                new AsyncNonCriticalComplianceOffloadAdapter(publisher, directExecutor);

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
}
