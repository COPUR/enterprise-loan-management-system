package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaMerchantClassification;

import java.util.Optional;

public interface CbdcShariaClassificationRepository {

    CbdcShariaMerchantClassification save(CbdcShariaMerchantClassification classification);

    Optional<CbdcShariaMerchantClassification> findByWalletId(String walletId);
}
