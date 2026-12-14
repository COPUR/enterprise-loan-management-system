package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.CheckStatus;
import com.amanahfi.compliance.domain.check.CheckType;
import com.amanahfi.compliance.domain.check.ComplianceCheck;
import com.amanahfi.compliance.domain.check.RiskScore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JpaComplianceCheckRepositoryAdapterTest {

    @Test
    void shouldDelegateSaveQueriesAndDeletesToSpringDataRepositoryAndMapper() {
        JpaComplianceCheckRepositoryAdapter.SpringDataComplianceCheckRepository springRepo =
                mock(JpaComplianceCheckRepositoryAdapter.SpringDataComplianceCheckRepository.class);
        CompliancePersistenceMapper mapper = new CompliancePersistenceMapper();
        JpaComplianceCheckRepositoryAdapter adapter = new JpaComplianceCheckRepositoryAdapter(springRepo, mapper);

        ComplianceCheck domain = ComplianceCheck.createAmlCheck("CUST-1", CheckType.CUSTOMER_ONBOARDING, "AML");
        ComplianceCheckJpaEntity entity = mapper.toEntity(domain);

        when(springRepo.saveAndFlush(any())).thenReturn(entity);
        when(springRepo.findById(domain.getCheckId())).thenReturn(Optional.of(entity));
        when(springRepo.findByEntityId("CUST-1")).thenReturn(List.of(entity));
        when(springRepo.findByStatus(CheckStatus.PENDING)).thenReturn(List.of(entity));
        when(springRepo.findByRequiresManualReviewTrue()).thenReturn(List.of(entity));
        when(springRepo.findByRequiresShariahBoardReviewTrue()).thenReturn(List.of(entity));
        when(springRepo.findByFinalRiskScore(RiskScore.LOW)).thenReturn(List.of(entity));
        when(springRepo.findByAssignedOfficerId("OFF-1")).thenReturn(List.of(entity));
        when(springRepo.findByArchivedTrue()).thenReturn(List.of(entity));
        when(springRepo.findByArchivedFalse()).thenReturn(List.of(entity));
        when(springRepo.existsById(domain.getCheckId())).thenReturn(true);
        when(springRepo.count()).thenReturn(1L);
        when(springRepo.countByStatus(CheckStatus.PENDING)).thenReturn(1L);

        assertThat(adapter.save(domain).getCheckId()).isEqualTo(domain.getCheckId());
        assertThat(adapter.findById(domain.getCheckId())).isPresent();
        assertThat(adapter.findByEntityId("CUST-1")).hasSize(1);
        assertThat(adapter.findByStatus(CheckStatus.PENDING)).hasSize(1);
        assertThat(adapter.findByRequiresManualReviewTrue()).hasSize(1);
        assertThat(adapter.findByRequiresShariahBoardReviewTrue()).hasSize(1);
        assertThat(adapter.findByFinalRiskScore(RiskScore.LOW)).hasSize(1);
        assertThat(adapter.findByAssignedOfficerId("OFF-1")).hasSize(1);
        assertThat(adapter.findByArchivedTrue()).hasSize(1);
        assertThat(adapter.findByArchivedFalse()).hasSize(1);
        assertThat(adapter.existsById(domain.getCheckId())).isTrue();
        assertThat(adapter.count()).isEqualTo(1L);
        assertThat(adapter.countByStatus(CheckStatus.PENDING)).isEqualTo(1L);
        adapter.deleteById(domain.getCheckId());
        verify(springRepo).deleteById(domain.getCheckId());
    }
}
