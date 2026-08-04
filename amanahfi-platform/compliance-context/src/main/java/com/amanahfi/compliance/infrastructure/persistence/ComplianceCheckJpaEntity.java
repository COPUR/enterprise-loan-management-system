package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.CheckStatus;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.ComplianceType;
import com.amanahfi.compliance.domain.check.RiskScore;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "compliance_checks", schema = "amanahfi_compliance")
class ComplianceCheckJpaEntity {
    @Id String checkId;
    @Column(nullable = false) String entityId;
    @Enumerated(EnumType.STRING) @Column(nullable = false) CheckType checkType;
    @Enumerated(EnumType.STRING) @Column(nullable = false) ComplianceType complianceType;
    @Column(nullable = false) String reason;
    @Enumerated(EnumType.STRING) @Column(nullable = false) CheckStatus status;
    @Column(nullable = false) LocalDateTime createdAt;
    LocalDateTime completedAt;
    LocalDateTime rejectedAt;
    LocalDateTime assignedAt;
    LocalDateTime screeningCompletedAt;
    String screeningFailureReason;
    LocalDateTime archivedAt;
    String assignedOfficerId;
    String assignmentNotes;
    String completionNotes;
    String rejectionReason;
    String archiveReason;
    @Column(nullable = false) boolean automated;
    @Column(nullable = false) boolean requiresManualReview;
    @Column(nullable = false) boolean requiresShariahBoardReview;
    @Enumerated(EnumType.STRING) RiskScore finalRiskScore;
    BigDecimal transactionAmount;
    @Column(length = 3) String transactionCurrency;
    String screeningId;
    String screeningProviderId;
    @Enumerated(EnumType.STRING) RiskScore screeningRiskScore;
    String screeningSummary;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") List<String> screeningFindings;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") List<String> watchlistMatches;
    @JdbcTypeCode(SqlTypes.JSON) @Column(columnDefinition = "jsonb") List<String> screeningRecommendations;
    LocalDateTime screeningDate;
    @Column(nullable = false) boolean archived;
    @OneToMany(mappedBy = "complianceCheck", cascade = CascadeType.ALL, orphanRemoval = true)
    List<ComplianceViolationJpaEntity> violations = new ArrayList<>();
}
