package com.bank.risk.infrastructure.persistence;

import com.bank.risk.domain.RiskAssessment;
import com.bank.risk.domain.port.out.RiskAssessmentRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@Profile("!test & !local")
public class JpaRiskAssessmentRepository implements RiskAssessmentRepository {

    private final SpringDataRiskAssessmentRepository springDataRepository;

    public JpaRiskAssessmentRepository(SpringDataRiskAssessmentRepository springDataRepository) {
        this.springDataRepository = springDataRepository;
    }

    @Override
    public RiskAssessment save(RiskAssessment assessment) {
        RiskAssessmentJpaEntity entity = RiskAssessmentJpaEntity.fromDomain(assessment);
        return springDataRepository.save(entity).toDomain();
    }

    @Override
    public Optional<RiskAssessment> findByTransactionId(String transactionId) {
        return springDataRepository.findByTransactionId(transactionId)
                .map(RiskAssessmentJpaEntity::toDomain);
    }

    interface SpringDataRiskAssessmentRepository extends JpaRepository<RiskAssessmentJpaEntity, Long> {
        Optional<RiskAssessmentJpaEntity> findByTransactionId(String transactionId);
    }
}
