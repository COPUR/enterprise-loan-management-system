package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcSupervisoryReportResult;
import java.util.Optional;

public interface CbdcSupervisoryReportRepository {
    Optional<CbdcSupervisoryReportResult> findByReportId(String reportId);
    CbdcSupervisoryReportResult save(CbdcSupervisoryReportResult report);
}
