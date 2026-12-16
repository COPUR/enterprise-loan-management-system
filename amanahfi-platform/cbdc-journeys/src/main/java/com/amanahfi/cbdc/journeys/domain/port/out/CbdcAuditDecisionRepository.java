package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import java.util.List;

public interface CbdcAuditDecisionRepository {
    CbdcAuditDecision save(CbdcAuditDecision decision);
    List<CbdcAuditDecision> findAllOrdered();
    long countAll();
}
