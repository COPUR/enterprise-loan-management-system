package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.HitlAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcHitlApproval;
import java.util.Optional;

public interface CbdcHitlApprovalRepository {
    CbdcHitlApproval save(CbdcHitlApproval approval);
    Optional<CbdcHitlApproval> findByIdForUpdate(String challengeId);
    HitlAggregateRow summarizeApprovals();
}
