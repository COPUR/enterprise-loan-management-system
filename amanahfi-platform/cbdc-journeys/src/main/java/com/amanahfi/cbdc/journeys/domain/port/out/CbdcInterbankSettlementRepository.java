package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcInterbankSettlement;
import java.util.Optional;

public interface CbdcInterbankSettlementRepository {
    Optional<CbdcInterbankSettlement> findBySettlementId(String settlementId);
    Optional<CbdcInterbankSettlement> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey);
    long countAll();
    CbdcInterbankSettlement save(CbdcInterbankSettlement settlement);
}
