package com.amanahfi.compliance.infrastructure.persistence;

import com.amanahfi.compliance.domain.check.CheckStatus;
import com.amanahfi.compliance.domain.check.ComplianceCheck;
import com.amanahfi.compliance.domain.check.RiskScore;
import com.amanahfi.compliance.port.out.ComplianceCheckRepository;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class JpaComplianceCheckRepositoryAdapter implements ComplianceCheckRepository {
    private final SpringDataComplianceCheckRepository repository;
    private final CompliancePersistenceMapper mapper;

    public JpaComplianceCheckRepositoryAdapter(
            SpringDataComplianceCheckRepository repository,
            CompliancePersistenceMapper mapper
    ) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override public ComplianceCheck save(ComplianceCheck check) {
        return mapper.toDomain(repository.saveAndFlush(mapper.toEntity(check)));
    }
    @Override public Optional<ComplianceCheck> findById(String id) {
        return repository.findById(id).map(mapper::toDomain);
    }
    @Override public List<ComplianceCheck> findByEntityId(String value) { return map(repository.findByEntityId(value)); }
    @Override public List<ComplianceCheck> findByStatus(CheckStatus value) { return map(repository.findByStatus(value)); }
    @Override public List<ComplianceCheck> findByRequiresManualReviewTrue() { return map(repository.findByRequiresManualReviewTrue()); }
    @Override public List<ComplianceCheck> findByRequiresShariahBoardReviewTrue() { return map(repository.findByRequiresShariahBoardReviewTrue()); }
    @Override public List<ComplianceCheck> findByFinalRiskScore(RiskScore value) { return map(repository.findByFinalRiskScore(value)); }
    @Override public List<ComplianceCheck> findByAssignedOfficerId(String value) { return map(repository.findByAssignedOfficerId(value)); }
    @Override public List<ComplianceCheck> findByArchivedTrue() { return map(repository.findByArchivedTrue()); }
    @Override public List<ComplianceCheck> findByArchivedFalse() { return map(repository.findByArchivedFalse()); }
    @Override public void deleteById(String id) { repository.deleteById(id); }
    @Override public boolean existsById(String id) { return repository.existsById(id); }
    @Override public long count() { return repository.count(); }
    @Override public long countByStatus(CheckStatus status) { return repository.countByStatus(status); }

    private List<ComplianceCheck> map(List<ComplianceCheckJpaEntity> entities) {
        return entities.stream().map(mapper::toDomain).toList();
    }

    interface SpringDataComplianceCheckRepository extends JpaRepository<ComplianceCheckJpaEntity, String> {
        List<ComplianceCheckJpaEntity> findByEntityId(String value);
        List<ComplianceCheckJpaEntity> findByStatus(CheckStatus value);
        List<ComplianceCheckJpaEntity> findByRequiresManualReviewTrue();
        List<ComplianceCheckJpaEntity> findByRequiresShariahBoardReviewTrue();
        List<ComplianceCheckJpaEntity> findByFinalRiskScore(RiskScore value);
        List<ComplianceCheckJpaEntity> findByAssignedOfficerId(String value);
        List<ComplianceCheckJpaEntity> findByArchivedTrue();
        List<ComplianceCheckJpaEntity> findByArchivedFalse();
        long countByStatus(CheckStatus status);
    }
}
