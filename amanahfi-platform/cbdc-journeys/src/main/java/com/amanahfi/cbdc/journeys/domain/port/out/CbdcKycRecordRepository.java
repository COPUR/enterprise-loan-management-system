package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcKycRecord;

import java.util.Optional;

public interface CbdcKycRecordRepository {
    Optional<CbdcKycRecord> findBySubject(String subject);

    CbdcKycRecord save(CbdcKycRecord record);
}
