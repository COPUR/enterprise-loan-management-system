package com.bank.compliance.infrastructure.persistence;

import com.bank.compliance.domain.ComplianceResult;
import com.bank.compliance.domain.port.out.ComplianceResultRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@Profile("!test & !local")
public class JpaComplianceResultRepository implements ComplianceResultRepository {

    private final SpringDataComplianceResultRepository springDataRepository;

    public JpaComplianceResultRepository(SpringDataComplianceResultRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public ComplianceResult save(ComplianceResult result) {
        ComplianceResultJpaEntity entity = ComplianceResultJpaEntity.fromDomain(result);
        return springDataRepository.save(entity).toDomain();
    }

    @Override
    public Optional<ComplianceResult> findByTransactionId(String transactionId) {
        return springDataRepository.findByTransactionId(transactionId)
                .map(ComplianceResultJpaEntity::toDomain);
    }

    interface SpringDataComplianceResultRepository extends JpaRepository<ComplianceResultJpaEntity, Long> {
        Optional<ComplianceResultJpaEntity> findByTransactionId(String transactionId);
    }
}
