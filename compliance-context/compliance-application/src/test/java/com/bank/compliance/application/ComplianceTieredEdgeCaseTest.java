package com.bank.compliance.application;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import com.bank.compliance.domain.port.out.NonCriticalComplianceOffloadPort;
import com.bank.compliance.domain.service.ComplianceRuleService;
import com.bank.compliance.domain.service.TieredComplianceStrategy;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Optional;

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
}
