package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.CheckStatus;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.ComplianceCheck;
import com.amanahfi.compliance.domain.check.ComplianceViolation;
import com.amanahfi.compliance.domain.check.SeverityLevel;
import com.amanahfi.compliance.domain.check.ViolationType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CompliancePersistenceMapperTest {

    @Test
    void shouldRoundTripPureAggregateThroughJpaModelsWithoutDomainEvents() {
        ComplianceCheck check = ComplianceCheck.createAmlCheck(
            "CUST-1", CheckType.CUSTOMER_ONBOARDING, "onboarding"
        );
        check.requireManualReviewAfterScreeningFailure("provider timeout");
        check.addViolation(ComplianceViolation.create(
            ViolationType.HIGH_RISK_JURISDICTION, SeverityLevel.HIGH, "jurisdiction review"
        ));
        CompliancePersistenceMapper mapper = new CompliancePersistenceMapper();

        ComplianceCheck restored = mapper.toDomain(mapper.toEntity(check));

        assertThat(restored.getCheckId()).isEqualTo(check.getCheckId());
        assertThat(restored.getStatus()).isEqualTo(CheckStatus.REQUIRES_REVIEW);
        assertThat(restored.getScreeningFailureReason()).isEqualTo("provider timeout");
        assertThat(restored.getViolations()).singleElement().satisfies(violation ->
            assertThat(violation.getViolationType()).isEqualTo(ViolationType.HIGH_RISK_JURISDICTION));
        assertThat(restored.getDomainEvents()).isEmpty();
    }
}
