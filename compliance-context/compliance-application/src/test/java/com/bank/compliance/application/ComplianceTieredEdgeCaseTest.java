package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.in.TieredComplianceOutcome;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadOutbox;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ComplianceTieredEdgeCaseTest {

    @Test
    void shouldGenerateNonZeroW3cTraceparentWhenMissingAndOffloadElevatedReviewTier() {
        ComplianceRuleService ruleService = new ComplianceRuleService();
        ComplianceResultRepository repository = mock(ComplianceResultRepository.class);
        NonCriticalComplianceOffloadPort offloadPort = mock(NonCriticalComplianceOffloadPort.class);
        ComplianceScreeningService service = new ComplianceScreeningService(
                ruleService, repository, new TieredComplianceStrategy(ruleService), offloadPort);

        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-PEP-1", "C-PEP", new BigDecimal("25000"), false, true, true);
        when(repository.findByTransactionId("TX-PEP-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TieredComplianceOutcome outcome = service.screenTiered(command, "   ");

        assertThat(outcome.result().getDecision()).isEqualTo(ComplianceDecision.REVIEW);
        assertThat(outcome.executionTier()).isEqualTo(ComplianceCheckTier.ELEVATED_SYNCHRONOUS);
        assertThat(outcome.asyncOffloaded()).isTrue();
        assertThat(outcome.offloadedChecks()).containsExactly(
                "PEP_PERIODIC_ENRICHMENT_AUDIT",
                "ENHANCED_DUE_DILIGENCE_REPORT"
        );

        ArgumentCaptor<NonCriticalComplianceOffloadEvent> captor =
                ArgumentCaptor.forClass(NonCriticalComplianceOffloadEvent.class);
        verify(offloadPort).offload(captor.capture());
        assertThat(captor.getValue().traceparent())
                .matches("^00-[0-9a-f]{32}-[0-9a-f]{16}-01$")
                .doesNotContain("00000000000000000000000000000000");
    }

    @Test
    void twoArgConstructorShouldUseDefaultNoOpOffloadWhenScreeningTiered() {
        ComplianceRuleService ruleService = new ComplianceRuleService();
        ComplianceResultRepository repository = mock(ComplianceResultRepository.class);
        ComplianceScreeningService service = new ComplianceScreeningService(ruleService, repository);

        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-2ARG-1", "C-2ARG", new BigDecimal("500"), false, true, false);
        when(repository.findByTransactionId("TX-2ARG-1")).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        TieredComplianceOutcome outcome = service.screenTiered(command, null);

        assertThat(outcome.result().getDecision()).isEqualTo(ComplianceDecision.PASS);
        assertThat(outcome.asyncOffloaded()).isTrue();
    }

    @Test
    void shouldRejectInvalidTraceparentBeforePersistingResult() {
        ComplianceRuleService ruleService = new ComplianceRuleService();
        ComplianceResultRepository repository = mock(ComplianceResultRepository.class);
        NonCriticalComplianceOffloadPort offloadPort = mock(NonCriticalComplianceOffloadPort.class);
        ComplianceScreeningService service = new ComplianceScreeningService(
                ruleService, repository, new TieredComplianceStrategy(ruleService), offloadPort);

        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-BADTRACE-1", "C-BAD", new BigDecimal("500"), false, true, false);
        when(repository.findByTransactionId("TX-BADTRACE-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.screenTiered(
                command, "00-00000000000000000000000000000000-00f067aa0ba902b7-01"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all-zero");

        verify(repository, never()).save(any());
        verify(offloadPort, never()).offload(any());
    }

    @Test
    void shouldRecoverPendingOffloadOnRetryWhenExecutorRejectedSubmissionAfterResultSaved() {
        ComplianceRuleService ruleService = new ComplianceRuleService();
        Map<String, ComplianceResult> savedStore = new ConcurrentHashMap<>();
        ComplianceResultRepository repository = new ComplianceResultRepository() {
            @Override
            public ComplianceResult save(ComplianceResult result) {
                savedStore.put(result.getTransactionId(), result);
                return result;
            }

            @Override
            public Optional<ComplianceResult> findByTransactionId(String transactionId) {
                return Optional.ofNullable(savedStore.get(transactionId));
            }
        };

        NonCriticalComplianceOffloadPort offloadPort = mock(NonCriticalComplianceOffloadPort.class);
        org.mockito.Mockito.doThrow(new RejectedExecutionException("executor queue full"))
                .doNothing()
                .when(offloadPort).offload(any());

        ComplianceScreeningService service = new ComplianceScreeningService(
                ruleService, repository, new TieredComplianceStrategy(ruleService), offloadPort);
        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-RETRY-OFFLOAD-1", "C-RETRY", new BigDecimal("500"), false, true, false);
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

        TieredComplianceOutcome firstAttempt = service.screenTiered(command, traceparent);
        assertThat(firstAttempt.result().getDecision()).isEqualTo(ComplianceDecision.PASS);
        assertThat(firstAttempt.asyncOffloaded()).isFalse();
        assertThat(savedStore).containsKey("TX-RETRY-OFFLOAD-1");

        TieredComplianceOutcome retryOutcome = service.screenTiered(command, traceparent);
        assertThat(retryOutcome.result()).isEqualTo(firstAttempt.result());
        assertThat(retryOutcome.asyncOffloaded()).isTrue();
        assertThat(retryOutcome.offloadedChecks()).containsExactlyInAnyOrder(
                "REGULATORY_BEHAVIORAL_ANALYTICS",
                "PEP_PERIODIC_ENRICHMENT_AUDIT"
        );

        TieredComplianceOutcome idempotentThirdAttempt = service.screenTiered(command, traceparent);
        assertThat(idempotentThirdAttempt.asyncOffloaded()).isFalse();
        assertThat(idempotentThirdAttempt.offloadedChecks()).isEmpty();
        verify(offloadPort, org.mockito.Mockito.times(2)).offload(any());
    }

    @Test
    void shouldDrainPendingOffloadsViaBoundedRecoverySweep() {
        ComplianceRuleService ruleService = new ComplianceRuleService();
        ComplianceResultRepository repository = mock(ComplianceResultRepository.class);
        when(repository.findByTransactionId(any())).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        NonCriticalComplianceOffloadPort offloadPort = mock(NonCriticalComplianceOffloadPort.class);
        AtomicReference<NonCriticalComplianceOffloadEvent> dispatches = new AtomicReference<>();
        org.mockito.Mockito.doThrow(new RejectedExecutionException("saturated"))
                .doAnswer(inv -> {
                    dispatches.set(inv.getArgument(0));
                    return null;
                })
                .when(offloadPort).offload(any());

        Map<String, NonCriticalComplianceOffloadEvent> pendingMap = new ConcurrentHashMap<>();
        NonCriticalComplianceOffloadOutbox outbox = new NonCriticalComplianceOffloadOutbox() {
            @Override
            public void recordPending(NonCriticalComplianceOffloadEvent event) {
                pendingMap.put(event.transactionId(), event);
            }

            @Override
            public Optional<NonCriticalComplianceOffloadEvent> findPendingByTransactionId(String transactionId) {
                return Optional.ofNullable(pendingMap.get(transactionId));
            }

            @Override
            public java.util.List<NonCriticalComplianceOffloadEvent> findPending(int limit) {
                return pendingMap.values().stream().limit(limit).toList();
            }

            @Override
            public void markDispatched(String transactionId) {
                pendingMap.remove(transactionId);
            }
        };

        ComplianceScreeningService service = new ComplianceScreeningService(
                ruleService, repository, new TieredComplianceStrategy(ruleService), offloadPort, outbox);
        ComplianceScreeningCommand command = new ComplianceScreeningCommand(
                "TX-SWEEP-1", "C-SWEEP", new BigDecimal("500"), false, true, false);

        TieredComplianceOutcome initial = service.screenTiered(command, "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(initial.asyncOffloaded()).isFalse();
        assertThat(pendingMap).containsKey("TX-SWEEP-1");

        int recovered = service.recoverPendingOffloads(10);
        assertThat(recovered).isEqualTo(1);
        assertThat(pendingMap).isEmpty();
        assertThat(dispatches.get().transactionId()).isEqualTo("TX-SWEEP-1");
    }
}
