package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.AmlScreeningResult;
import com.amanahfi.compliance.domain.check.ComplianceCheck;
import com.amanahfi.compliance.domain.check.ComplianceViolation;
import com.amanahfi.shared.domain.money.Money;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
class CompliancePersistenceMapper {

    ComplianceCheckJpaEntity toEntity(ComplianceCheck check) {
        ComplianceCheckJpaEntity entity = new ComplianceCheckJpaEntity();
        entity.checkId = check.getCheckId();
        entity.entityId = check.getEntityId();
        entity.checkType = check.getCheckType();
        entity.complianceType = check.getComplianceType();
        entity.reason = check.getReason();
        entity.status = check.getStatus();
        entity.createdAt = check.getCreatedAt();
        entity.completedAt = check.getCompletedAt();
        entity.rejectedAt = check.getRejectedAt();
        entity.assignedAt = check.getAssignedAt();
        entity.screeningCompletedAt = check.getScreeningCompletedAt();
        entity.screeningFailureReason = check.getScreeningFailureReason();
        entity.archivedAt = check.getArchivedAt();
        entity.assignedOfficerId = check.getAssignedOfficerId();
        entity.assignmentNotes = check.getAssignmentNotes();
        entity.completionNotes = check.getCompletionNotes();
        entity.rejectionReason = check.getRejectionReason();
        entity.archiveReason = check.getArchiveReason();
        entity.automated = check.isAutomated();
        entity.requiresManualReview = check.isRequiresManualReview();
        entity.requiresShariahBoardReview = check.isRequiresShariahBoardReview();
        entity.finalRiskScore = check.getFinalRiskScore();
        if (check.getTransactionAmount() != null) {
            entity.transactionAmount = check.getTransactionAmount().getAmount();
            entity.transactionCurrency = check.getTransactionAmount().getCurrency();
        }
        mapScreening(check.getAmlScreeningResult(), entity);
        entity.archived = check.isArchived();
        entity.violations = check.getViolations().stream().map(v -> toEntity(v, entity)).toList();
        return entity;
    }

    ComplianceCheck toDomain(ComplianceCheckJpaEntity entity) {
        Money amount = entity.transactionAmount == null ? null
            : Money.of(entity.transactionAmount, entity.transactionCurrency);
        AmlScreeningResult screening = entity.screeningRiskScore == null ? null : AmlScreeningResult.builder()
            .screeningId(entity.screeningId)
            .entityId(entity.entityId)
            .providerId(entity.screeningProviderId)
            .riskScore(entity.screeningRiskScore)
            .summary(entity.screeningSummary)
            .findings(copy(entity.screeningFindings))
            .watchlistMatches(copy(entity.watchlistMatches))
            .recommendations(copy(entity.screeningRecommendations))
            .screeningDate(entity.screeningDate)
            .build();
        List<ComplianceViolation> violations = entity.violations.stream().map(this::toDomain).toList();
        return ComplianceCheck.rehydrate(new ComplianceCheck.ComplianceCheckSnapshot(
            entity.checkId, entity.entityId, entity.checkType, entity.complianceType, entity.reason,
            entity.status, entity.createdAt, entity.completedAt, entity.rejectedAt, entity.assignedAt,
            entity.screeningCompletedAt, entity.screeningFailureReason, entity.archivedAt,
            entity.assignedOfficerId, entity.assignmentNotes, entity.completionNotes,
            entity.rejectionReason, entity.archiveReason, entity.automated, entity.requiresManualReview,
            entity.requiresShariahBoardReview, entity.finalRiskScore, amount, screening, entity.archived,
            violations
        ));
    }

    private static void mapScreening(AmlScreeningResult screening, ComplianceCheckJpaEntity entity) {
        if (screening == null) {
            return;
        }
        entity.screeningId = screening.getScreeningId();
        entity.screeningProviderId = screening.getProviderId();
        entity.screeningRiskScore = screening.getRiskScore();
        entity.screeningSummary = screening.getSummary();
        entity.screeningFindings = copy(screening.getFindings());
        entity.watchlistMatches = copy(screening.getWatchlistMatches());
        entity.screeningRecommendations = copy(screening.getRecommendations());
        entity.screeningDate = screening.getScreeningDate();
    }

    private static ComplianceViolationJpaEntity toEntity(
            ComplianceViolation violation,
            ComplianceCheckJpaEntity check
    ) {
        ComplianceViolationJpaEntity entity = new ComplianceViolationJpaEntity();
        entity.violationId = violation.getViolationId();
        entity.violationType = violation.getViolationType();
        entity.description = violation.getDescription();
        entity.severityLevel = violation.getSeverityLevel();
        entity.detectedAt = violation.getDetectedAt();
        entity.complianceCheck = check;
        return entity;
    }

    private ComplianceViolation toDomain(ComplianceViolationJpaEntity entity) {
        return ComplianceViolation.rehydrate(
            entity.violationId, entity.violationType, entity.description, entity.severityLevel, entity.detectedAt
        );
    }

    private static List<String> copy(List<String> values) {
        return values == null ? new ArrayList<>() : new ArrayList<>(values);
    }
}
