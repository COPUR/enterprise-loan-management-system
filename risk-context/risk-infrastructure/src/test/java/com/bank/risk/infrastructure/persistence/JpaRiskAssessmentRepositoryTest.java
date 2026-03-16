package com.bank.risk.infrastructure.persistence;

import com.bank.risk.domain.RiskAssessment;
import com.bank.risk.domain.RiskDecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaRiskAssessmentRepositoryTest {

    @Test
    void shouldPersistAndMapBackToDomain() {
        JpaRiskAssessmentRepository.SpringDataRiskAssessmentRepository springData =
                mock(JpaRiskAssessmentRepository.SpringDataRiskAssessmentRepository.class);

        JpaRiskAssessmentRepository repository = new JpaRiskAssessmentRepository(springData);
        RiskAssessment assessment = RiskAssessment.reconstitute(
                "RISK-100",
                "TX-100",
                new BigDecimal("10.25"),
                "AED",
                20,
                RiskDecision.ALLOW,
                List.of("COMPLIANT"),
                Instant.parse("2026-03-16T12:00:00Z")
        );

        when(springData.save(any(RiskAssessmentJpaEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0, RiskAssessmentJpaEntity.class));

        RiskAssessment saved = repository.save(assessment);

        verify(springData).save(any(RiskAssessmentJpaEntity.class));
        assertThat(saved.getId().getValue()).isEqualTo("RISK-100");
        assertThat(saved.getTransactionId()).isEqualTo("TX-100");
    }

    @Test
    void shouldFindByTransactionId() {
        JpaRiskAssessmentRepository.SpringDataRiskAssessmentRepository springData =
                mock(JpaRiskAssessmentRepository.SpringDataRiskAssessmentRepository.class);

        JpaRiskAssessmentRepository repository = new JpaRiskAssessmentRepository(springData);
        RiskAssessment assessment = RiskAssessment.reconstitute(
                "RISK-101",
                "TX-101",
                new BigDecimal("999.99"),
                "AED",
                95,
                RiskDecision.BLOCK,
                List.of("SANCTIONS_HIT"),
                Instant.parse("2026-03-16T12:30:00Z")
        );
        RiskAssessmentJpaEntity entity = RiskAssessmentJpaEntity.fromDomain(assessment);

        when(springData.findByTransactionId("TX-101")).thenReturn(Optional.of(entity));
        when(springData.findByTransactionId("TX-404")).thenReturn(Optional.empty());

        assertThat(repository.findByTransactionId("TX-101"))
                .isPresent()
                .get()
                .extracting(RiskAssessment::getDecision)
                .isEqualTo(RiskDecision.BLOCK);
        assertThat(repository.findByTransactionId("TX-404")).isEmpty();
    }
}
