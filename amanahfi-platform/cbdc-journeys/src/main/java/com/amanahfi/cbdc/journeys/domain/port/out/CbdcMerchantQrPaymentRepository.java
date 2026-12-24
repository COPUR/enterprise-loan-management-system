package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMerchantQrPayment;

import java.util.Optional;

public interface CbdcMerchantQrPaymentRepository {
    CbdcMerchantQrPayment save(CbdcMerchantQrPayment payment);
    Optional<CbdcMerchantQrPayment> findByPaymentId(String paymentId);
    Optional<CbdcMerchantQrPayment> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey);
}
