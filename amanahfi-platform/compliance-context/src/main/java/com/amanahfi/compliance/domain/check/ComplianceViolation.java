package com.amanahfi.compliance.domain.check;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Compliance Violation Entity
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ComplianceViolation {

    private String violationId;

    private ViolationType violationType;

    private String description;

    private SeverityLevel severityLevel;

    private LocalDateTime detectedAt;

    private ComplianceCheck complianceCheck;

    public ComplianceViolation(ViolationType violationType, String description, SeverityLevel severityLevel) {
        this.violationId = generateViolationId();
        this.violationType = violationType;
        this.description = description;
        this.severityLevel = severityLevel;
        this.detectedAt = LocalDateTime.now();
    }
    
    /**
     * Factory method to create a compliance violation
     */
    public static ComplianceViolation create(ViolationType violationType, SeverityLevel severityLevel, String description) {
        return new ComplianceViolation(violationType, description, severityLevel);
    }

    public static ComplianceViolation rehydrate(
            String violationId,
            ViolationType violationType,
            String description,
            SeverityLevel severityLevel,
            LocalDateTime detectedAt
    ) {
        ComplianceViolation violation = new ComplianceViolation();
        violation.violationId = violationId;
        violation.violationType = violationType;
        violation.description = description;
        violation.severityLevel = severityLevel;
        violation.detectedAt = detectedAt;
        return violation;
    }

    void assignToCheck(ComplianceCheck check) {
        this.complianceCheck = check;
    }

    private String generateViolationId() {
        return "VIO-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
