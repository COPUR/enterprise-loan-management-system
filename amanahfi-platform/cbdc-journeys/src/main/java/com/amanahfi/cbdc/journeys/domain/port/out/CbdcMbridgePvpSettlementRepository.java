package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcMbridgePvpSettlement;

import java.util.Optional;

public interface CbdcMbridgePvpSettlementRepository {
    CbdcMbridgePvpSettlement save(CbdcMbridgePvpSettlement settlement);
    Optional<CbdcMbridgePvpSettlement> findByQuoteId(String quoteId);
    Optional<CbdcMbridgePvpSettlement> findBySourceWalletIdAndIdempotencyKey(String sourceWalletId, String idempotencyKey);
}
