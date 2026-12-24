package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcOfflineReconciliationRecord;

import java.util.Optional;

public interface CbdcOfflineVoucherRepository {
    CbdcOfflineReconciliationRecord save(CbdcOfflineReconciliationRecord record);
    Optional<CbdcOfflineReconciliationRecord> findByVoucherId(String voucherId);
    Optional<CbdcOfflineReconciliationRecord> findByPayerWalletIdAndIdempotencyKey(String payerWalletId, String idempotencyKey);
}
