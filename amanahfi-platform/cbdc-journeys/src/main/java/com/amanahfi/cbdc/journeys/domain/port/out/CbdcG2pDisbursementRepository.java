package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcG2pDisbursement;

import java.util.Optional;

public interface CbdcG2pDisbursementRepository {
    CbdcG2pDisbursement save(CbdcG2pDisbursement batch);
    Optional<CbdcG2pDisbursement> findByBatchId(String batchId);
    Optional<CbdcG2pDisbursement> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey);
}
