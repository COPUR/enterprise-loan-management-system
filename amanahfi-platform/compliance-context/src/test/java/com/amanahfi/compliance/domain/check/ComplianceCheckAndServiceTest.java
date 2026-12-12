package com.amanahfi.compliance.domain.check;

import com.amanahfi.compliance.application.ComplianceApplicationService;
import com.amanahfi.compliance.port.out.ComplianceCheckRepository;
import com.amanahfi.compliance.port.out.ExternalAmlProvider;
import com.amanahfi.shared.domain.money.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ComplianceCheckAndServiceTest {

    @Test
    void shouldExecuteFullAmlShariaTransactionViolationReportingAndArchivalLifecycle() {
        ComplianceCheck sharia = ComplianceCheck.createShariahCheck("MUR-1", CheckType.CONTRACT_REVIEW, "Board review");
        assertThat(sharia.isShariahCompliant()).isTrue();
        assertThat(sharia.allowsInterestBasedTransactions()).isFalse();
        assertThat(sharia.requiresAssetBacking()).isTrue();
        assertThat(sharia.prohibitsExcessiveUncertainty()).isTrue();
        assertThat(sharia.requiresManualReview()).isTrue();
        assertThat(sharia.requiresShariahBoardReview()).isTrue();
        assertThat(sharia.maintainsAuditTrail()).isTrue();

        ComplianceCheck txHigh = ComplianceCheck.createTransactionCheck(
                "TX-HIGH", Money.aed(new BigDecimal("15000.00")), "High value");
        assertThat(txHigh.isHighValueTransaction()).isTrue();
        assertThat(txHigh.requiresEnhancedDueDiligence()).isTrue();
        assertThat(txHigh.meetsCbuaeRequirements()).isTrue();

        AmlScreeningResult highRisk = AmlScreeningResult.builder()
                .screeningId("SCR-1")
                .entityId("TX-HIGH")
                .providerId("REGULA")
                .riskScore(RiskScore.HIGH)
                .summary("Match")
                .findings(List.of("PEP"))
                .watchlistMatches(List.of("OFAC"))
                .recommendations(List.of("Escalate"))
                .screeningDate(LocalDateTime.now())
                .highRisk(true)
                .build();
        assertThat(highRisk.hasFindings()).isTrue();
        assertThat(highRisk.isHighRisk()).isTrue();

        txHigh.performAutomatedScreening(highRisk);
        assertThat(txHigh.getStatus()).isEqualTo(CheckStatus.REQUIRES_REVIEW);
        assertThatThrownBy(() -> txHigh.performAutomatedScreening(highRisk))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> txHigh.generateReport()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> txHigh.archive("early")).isInstanceOf(IllegalStateException.class);

        txHigh.assignToOfficer("OFF-1", "Investigating");
        assertThat(txHigh.getStatus()).isEqualTo(CheckStatus.UNDER_INVESTIGATION);

        txHigh.addViolation(ComplianceViolation.create(ViolationType.SUSPICIOUS_TRANSACTION_PATTERN, SeverityLevel.LOW, "Minor"));
        txHigh.addViolation(ComplianceViolation.create(ViolationType.SANCTIONS_LIST_MATCH, SeverityLevel.MEDIUM, "Warn"));
        txHigh.addViolation(ComplianceViolation.create(ViolationType.INCOMPLETE_DOCUMENTATION, SeverityLevel.HIGH, "Serious"));
        txHigh.addViolation(ComplianceViolation.create(ViolationType.SHARIA_NON_COMPLIANCE, SeverityLevel.CRITICAL, "Severe"));
        assertThat(txHigh.hasViolations()).isTrue();
        assertThat(txHigh.getHighestSeverityLevel()).isEqualTo(SeverityLevel.CRITICAL);
        assertThat(txHigh.calculateComplianceScore()).isZero();

        txHigh.complete("OFF-1", "Resolved", RiskScore.LOW);
        assertThat(txHigh.followsKycProcedures()).isTrue();
        ComplianceReport lowReport = txHigh.generateReport();
        assertThat(lowReport.getRiskAssessment()).contains("Low risk");

        txHigh.archive("Retained 5y");
        assertThat(txHigh.isArchived()).isTrue();
        assertThat(txHigh.getDomainEvents()).isNotEmpty();
        txHigh.clearDomainEvents();
        assertThat(txHigh.getDomainEvents()).isEmpty();

        ComplianceCheck rejected = ComplianceCheck.createAmlCheck("CUST-R", CheckType.CUSTOMER_ONBOARDING, "KYC");
        rejected.performAutomatedScreening(AmlScreeningResult.builder().riskScore(RiskScore.MEDIUM).build());
        rejected.requireManualReviewAfterScreeningFailure("Timeout");
        rejected.reject("OFF-2", "Sanctions match");
        ComplianceReport highRiskReport = ComplianceReport.generate(rejected);
        assertThat(highRiskReport.getRiskAssessment()).contains("High risk");
        assertThat(rejected.getHighestSeverityLevel()).isEqualTo(SeverityLevel.LOW);
        assertThatThrownBy(() -> rejected.requireManualReviewAfterScreeningFailure("done"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rejected.assignToOfficer("OFF-X", "n"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rejected.complete("OFF-X", "n", RiskScore.LOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> rejected.reject("OFF-X", "n"))
                .isInstanceOf(IllegalStateException.class);

        assertThat(RiskScore.CRITICAL.isHigherThan(RiskScore.HIGH)).isTrue();
        assertThat(RiskScore.fromValue(null)).isEqualTo(RiskScore.LOW);
        assertThat(RiskScore.fromValue(20)).isEqualTo(RiskScore.LOW);
        assertThat(RiskScore.fromValue(40)).isEqualTo(RiskScore.MEDIUM);
        assertThat(RiskScore.fromValue(65)).isEqualTo(RiskScore.HIGH);
        assertThat(RiskScore.fromPercentage(90)).isEqualTo(RiskScore.CRITICAL);
        assertThat(SeverityLevel.CRITICAL.isHigherThan(SeverityLevel.HIGH)).isTrue();
    }

    @Test
    void shouldOrchestrateAllComplianceApplicationServiceCommandsAndQueries() {
        ComplianceCheckRepository repo = mock(ComplianceCheckRepository.class);
        ExternalAmlProvider aml = mock(ExternalAmlProvider.class);
        java.util.Map<String, ComplianceCheck> store = new java.util.HashMap<>();
        when(repo.save(any())).thenAnswer(inv -> {
            ComplianceCheck c = inv.getArgument(0);
            store.put(c.getCheckId(), c);
            return c;
        });
        when(repo.findById(any())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(aml.performScreening(any(), any())).thenReturn(AmlScreeningResult.builder()
                .screeningId("S-OK").riskScore(RiskScore.LOW).build());

        ComplianceApplicationService svc = new ComplianceApplicationService(repo, aml);
        String amlId = svc.initiateCustomerAmlCheck("CUST-10", "Onboarding");
        String shariaId = svc.initiateShariahComplianceCheck("MUR-10", "Sharia");
        String txId = svc.initiateTransactionMonitoring("TX-10", Money.aed(new BigDecimal("25000.00")), "HV");
        assertThat(amlId).startsWith("CHK-");
        assertThat(txId).startsWith("CHK-");

        svc.assignCheckToOfficer(shariaId, "SSB-1", "Assign");
        svc.addViolationToCheck(shariaId, ViolationType.INCOMPLETE_DOCUMENTATION, SeverityLevel.MEDIUM, "Check doc");
        svc.approveComplianceCheck(shariaId, "SSB-1", "OK", RiskScore.MEDIUM);
        assertThat(svc.generateComplianceReport(shariaId).getRiskAssessment()).contains("Medium risk");
        svc.archiveComplianceCheck(shariaId, "Done");

        svc.rejectComplianceCheck(txId, "OFF-9", "Rejected");

        svc.findComplianceCheck(amlId);
        svc.findComplianceChecksForEntity("CUST-10");
        svc.findComplianceChecksByStatus(CheckStatus.APPROVED);
        svc.findChecksRequiringManualReview();
        svc.findChecksRequiringShariahReview();
        svc.findHighRiskChecks();

        verify(repo).findByEntityId("CUST-10");
        verify(repo).findByStatus(CheckStatus.APPROVED);
        verify(repo).findByFinalRiskScore(RiskScore.HIGH);
        assertThatThrownBy(() -> svc.assignCheckToOfficer("MISSING", "O", "n"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
