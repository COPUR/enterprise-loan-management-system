package com.bank.compliance.domain.service;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.command.ComplianceScreeningCommand;
import com.bank.compliance.domain.event.NonCriticalComplianceOffloadEvent;
import com.bank.compliance.domain.tier.ComplianceCheckTier;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TieredComplianceStrategyTest {

    private final TieredComplianceStrategy strategy = new TieredComplianceStrategy(new ComplianceRuleService());

    @Test
    void shouldClassifyPassReviewAndFailIntoExpectedTiers() {
        var passPlan = strategy.evaluate(new ComplianceScreeningCommand(
                "TX-PASS", "C1", new BigDecimal("500"), false, true, false));
        var reviewPlan = strategy.evaluate(new ComplianceScreeningCommand(
                "TX-REV", "C1", new BigDecimal("15000"), false, true, true));
        var failPlan = strategy.evaluate(new ComplianceScreeningCommand(
                "TX-FAIL", "C1", new BigDecimal("500"), true, true, false));

        assertThat(passPlan.executionTier()).isEqualTo(ComplianceCheckTier.ASYNC_OFFLOAD);
        assertThat(passPlan.nonCriticalChecks()).containsExactly(
                "REGULATORY_BEHAVIORAL_ANALYTICS", "PEP_PERIODIC_ENRICHMENT_AUDIT");

        assertThat(reviewPlan.executionTier()).isEqualTo(ComplianceCheckTier.ELEVATED_SYNCHRONOUS);
        assertThat(reviewPlan.nonCriticalChecks()).containsExactly(
                "PEP_PERIODIC_ENRICHMENT_AUDIT", "ENHANCED_DUE_DILIGENCE_REPORT");

        assertThat(failPlan.executionTier()).isEqualTo(ComplianceCheckTier.CRITICAL_SYNCHRONOUS);
        assertThat(failPlan.nonCriticalChecks()).isEmpty();
    }

    @Test
    void shouldRejectInvalidOrAllZeroTraceparentOnOffloadEvent() {
        assertThatThrownBy(() -> NonCriticalComplianceOffloadEvent.of(
                "TX-1", "C1", ComplianceCheckTier.ASYNC_OFFLOAD, ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-00000000000000000000000000000000-00f067aa0ba902b7-01"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all-zero");

        assertThatThrownBy(() -> NonCriticalComplianceOffloadEvent.of(
                "TX-1", "C1", ComplianceCheckTier.ASYNC_OFFLOAD, ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all-zero");

        assertThatThrownBy(() -> NonCriticalComplianceOffloadEvent.of(
                "TX-1", "C1", ComplianceCheckTier.ASYNC_OFFLOAD, ComplianceDecision.PASS,
                List.of(),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offloadedChecks");

        var valid = new NonCriticalComplianceOffloadEvent(
                "evt-1", "TX-1", "C1", ComplianceCheckTier.ASYNC_OFFLOAD, ComplianceDecision.PASS,
                List.of("REGULATORY_BEHAVIORAL_ANALYTICS"),
                "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                Instant.now()
        );
        assertThat(valid.eventId()).isEqualTo("evt-1");
    }
}
