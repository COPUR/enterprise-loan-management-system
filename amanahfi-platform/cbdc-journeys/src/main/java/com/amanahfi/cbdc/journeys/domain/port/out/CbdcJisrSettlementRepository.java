package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcJisrSettlement;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CbdcJisrSettlementRepository {

    CbdcJisrSettlement saveNew(CbdcJisrSettlement settlement);

    CbdcJisrSettlement saveUpdated(CbdcJisrSettlement settlement);

    Optional<CbdcJisrSettlement> findByCorridorAndIdempotencyKey(String corridorId, String idempotencyKey);

    Optional<CbdcJisrSettlement> findByIdForUpdate(String settlementId);

    List<CbdcJisrSettlement> findByCorridorKeyset(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    );
}
