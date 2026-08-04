package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.SeverityLevel;
import com.amanahfi.compliance.domain.check.ViolationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "compliance_violations", schema = "amanahfi_compliance")
class ComplianceViolationJpaEntity {
    @Id String violationId;
    @Enumerated(EnumType.STRING) @Column(nullable = false) ViolationType violationType;
    @Column(nullable = false) String description;
    @Enumerated(EnumType.STRING) @Column(nullable = false) SeverityLevel severityLevel;
    @Column(nullable = false) LocalDateTime detectedAt;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "compliance_check_id", nullable = false)
    ComplianceCheckJpaEntity complianceCheck;
}
