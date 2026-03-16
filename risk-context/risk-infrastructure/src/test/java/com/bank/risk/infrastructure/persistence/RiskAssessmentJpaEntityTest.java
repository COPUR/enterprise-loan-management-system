package com.bank.risk.infrastructure.persistence;

import com.bank.risk.domain.RiskAssessment;
import com.bank.risk.domain.RiskDecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RiskAssessmentJpaEntityTest {

    @Test
    void shouldMapDomainToEntityAndBack() {
        RiskAssessment domain = RiskAssessment.reconstitute(
                "RISK-777",
                "TX-777",
                new BigDecimal("350.40"),
                "AED",
                40,
                RiskDecision.ALLOW,
                List.of("LOW_RISK"),
                Instant.parse("2026-03-16T11:00:00Z")
        );

        RiskAssessmentJpaEntity entity = RiskAssessmentJpaEntity.fromDomain(domain);
        RiskAssessment remapped = entity.toDomain();

        assertThat(entity.getAssessmentId()).isEqualTo("RISK-777");
        assertThat(entity.getTransactionId()).isEqualTo("TX-777");
        assertThat(entity.getDecision()).isEqualTo(RiskDecision.ALLOW);
        assertThat(entity.getReasons()).containsExactly("LOW_RISK");
        assertThat(remapped.getId().getValue()).isEqualTo("RISK-777");
        assertThat(remapped.getAmount()).isEqualByComparingTo("350.40");
        assertThat(remapped.getAssessedAt()).isEqualTo(Instant.parse("2026-03-16T11:00:00Z"));
    }
}
