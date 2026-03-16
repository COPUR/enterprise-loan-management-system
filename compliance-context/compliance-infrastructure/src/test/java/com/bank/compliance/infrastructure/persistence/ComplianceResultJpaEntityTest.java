package com.bank.compliance.infrastructure.persistence;

import com.bank.compliance.domain.ComplianceDecision;
import com.bank.compliance.domain.ComplianceResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ComplianceResultJpaEntityTest {

    @Test
    void shouldMapDomainToJpaAndBack() {
        ComplianceResult domain = ComplianceResult.reconstitute(
                "CMP-777",
                "TX-101",
                "CUST-9",
                ComplianceDecision.REVIEW,
                List.of("SANCTION_POSSIBLE", "PEP_REVIEW"),
                Instant.parse("2026-03-16T09:00:00Z")
        );

        ComplianceResultJpaEntity entity = ComplianceResultJpaEntity.fromDomain(domain);
        ComplianceResult restored = entity.toDomain();

        assertThat(entity.getResultId()).isEqualTo("CMP-777");
        assertThat(entity.getTransactionId()).isEqualTo("TX-101");
        assertThat(entity.getCustomerId()).isEqualTo("CUST-9");
        assertThat(entity.getDecision()).isEqualTo(ComplianceDecision.REVIEW);
        assertThat(entity.getReasons()).containsExactly("SANCTION_POSSIBLE", "PEP_REVIEW");
        assertThat(entity.getCheckedAt()).isEqualTo(Instant.parse("2026-03-16T09:00:00Z"));

        assertThat(restored.getId().getValue()).isEqualTo("CMP-777");
        assertThat(restored.getTransactionId()).isEqualTo("TX-101");
        assertThat(restored.getCustomerId()).isEqualTo("CUST-9");
        assertThat(restored.getDecision()).isEqualTo(ComplianceDecision.REVIEW);
        assertThat(restored.getReasons()).containsExactly("SANCTION_POSSIBLE", "PEP_REVIEW");
        assertThat(restored.getCheckedAt()).isEqualTo(Instant.parse("2026-03-16T09:00:00Z"));
    }
}
