package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTokenisedAssetDvp;

import java.util.Optional;

public interface CbdcTokenisedAssetDvpRepository {
    CbdcTokenisedAssetDvp save(CbdcTokenisedAssetDvp settlement);
    Optional<CbdcTokenisedAssetDvp> findByDvpOrderId(String dvpOrderId);
    Optional<CbdcTokenisedAssetDvp> findByBuyerWalletIdAndIdempotencyKey(String buyerWalletId, String idempotencyKey);
}
