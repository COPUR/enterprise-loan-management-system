package com.amanahfi.cbdc.journeys.infrastructure.adapter.out.persistence;

import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcKycRecordRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class JpaKycRecordRepositoryAdapter implements CbdcKycRecordRepository {

    private final SpringDataCbdcKycRecordRepository kycJpa;

    public JpaKycRecordRepositoryAdapter(SpringDataCbdcKycRecordRepository kycJpa) {
        this.kycJpa = kycJpa;
    }

    @Override
    public Optional<CbdcKycRecord> findBySubject(String subject) {
        return kycJpa.findById(subject).map(CbdcKycRecordEntity::toDomain);
    }

    @Override
    public CbdcKycRecord save(CbdcKycRecord record) {
        return kycJpa.save(CbdcKycRecordEntity.fromDomain(record)).toDomain();
    }
}
