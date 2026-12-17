package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TieredComplianceStrategyTest {

    @Mock
    private ComplianceResultRepository repository;

    @Mock
    private NonCriticalComplianceOffloadPort offloadPort;

    @Test
    void shouldFailFastSynchronouslyForSanctionsWithoutOffloadingNonCriticalChecks() {
        TieredComplianceStrategy strategy = new TieredComplianceStrategy(new ComplianceRuleService());
        ComplianceScreeningService service = new ComplianceScreeningService(
                new ComplianceRuleService(), repository, strategy, offloadPort);
        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-SANCTIONS-1", "CUST-1", new BigDecimal("500.00"), true, true, true);

        when(repository.findByTransactionId("TX-SANCTIONS-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var outcome = service.screenTiered(command, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

        assertThat(outcome.result().getDecision()).isEqualTo(ComplianceDecision.FAIL);
        assertThat(outcome.executionTier()).isEqualTo(ComplianceCheckTier.CRITICAL_SYNCHRONOUS);
        assertThat(outcome.asyncOffloaded()).isFalse();
        verify(offloadPort, never()).offload(any());
    }

    @Test
    void shouldApproveCriticalTierAndOffloadNonCriticalChecksAsynchronouslyWithTraceparent() {
        TieredComplianceStrategy strategy = new TieredComplianceStrategy(new ComplianceRuleService());
        ComplianceScreeningService service = new ComplianceScreeningService(
                new ComplianceRuleService(), repository, strategy, offloadPort);
        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-PASS-1", "CUST-2", new BigDecimal("750.00"), false, true, false);
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

        when(repository.findByTransactionId("TX-PASS-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var outcome = service.screenTiered(command, traceparent);

        assertThat(outcome.result().getDecision()).isEqualTo(ComplianceDecision.PASS);
        assertThat(outcome.executionTier()).isEqualTo(ComplianceCheckTier.ASYNC_OFFLOAD);
        assertThat(outcome.asyncOffloaded()).isTrue();

        ArgumentCaptor<NonCriticalComplianceOffloadEvent> captor =
                ArgumentCaptor.forClass(NonCriticalComplianceOffloadEvent.class);
        verify(offloadPort).offload(captor.capture());
        NonCriticalComplianceOffloadEvent event = captor.getValue();
        assertThat(event.transactionId()).isEqualTo("TX-PASS-1");
        assertThat(event.customerId()).isEqualTo("CUST-2");
        assertThat(event.traceparent()).isEqualTo(traceparent);
        assertThat(event.offloadedChecks()).containsExactlyInAnyOrder(
                "REGULATORY_BEHAVIORAL_ANALYTICS",
                "PEP_PERIODIC_ENRICHMENT_AUDIT"
        );
    }

    @Test
    void shouldReplayExistingResultWithoutDuplicateAsyncOffload() {
        TieredComplianceStrategy strategy = new TieredComplianceStrategy(new ComplianceRuleService());
        ComplianceScreeningService service = new ComplianceScreeningService(
                new ComplianceRuleService(), repository, strategy, offloadPort);
        ComplianceResult existing = ComplianceResult.create(
                "TX-IDEMP-1", "CUST-3", ComplianceDecision.PASS, java.util.List.of("COMPLIANT"));
        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-IDEMP-1", "CUST-3", new BigDecimal("250.00"), false, true, false);

        when(repository.findByTransactionId("TX-IDEMP-1")).thenReturn(Optional.of(existing));

        var outcome = service.screenTiered(command, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");

        assertThat(outcome.result()).isEqualTo(existing);
        assertThat(outcome.asyncOffloaded()).isFalse();
        verify(offloadPort, never()).offload(any());
    }
}
