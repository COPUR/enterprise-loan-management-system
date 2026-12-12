package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcPrivacyPaymentRecord;

import java.util.Optional;

public interface CbdcPrivacyPaymentRepository {
    Optional<CbdcPrivacyPaymentRecord> findByTransferId(String transferId);
    Optional<CbdcPrivacyPaymentRecord> findByPayerWalletIdAndIdempotencyKey(String payerWalletId, String idempotencyKey);
    CbdcPrivacyPaymentRecord save(CbdcPrivacyPaymentRecord record);
}
