package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcShariaScreening;
import java.util.Optional;

public interface CbdcShariaScreeningRepository {
    Optional<CbdcShariaScreening> findByScreeningId(String screeningId);
    Optional<CbdcShariaScreening> findBySenderWalletIdAndIdempotencyKey(String senderWalletId, String idempotencyKey);
    CbdcShariaScreening save(CbdcShariaScreening screening);
}
