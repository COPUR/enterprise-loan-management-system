package com.amanahfi.cbdc.journeys.jisrkz.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrKazakhstanSettlement;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CbdcJisrKazakhstanSettlementRepository {

    CbdcJisrKazakhstanSettlement save(CbdcJisrKazakhstanSettlement settlement);

    void insertAuditAppendOnly(CbdcAuditDecision decision);

    void insertLedgerEntryAppendOnly(CbdcLedgerEntry entry);

    void insertOutboxAppendOnly(CbdcOutboxEvent event);

    Optional<CbdcJisrKazakhstanSettlement> findById(String settlementId);

    Optional<CbdcJisrKazakhstanSettlement> findByCorridorAndIdempotencyKey(
            String corridorId,
            String idempotencyKey
    );

    List<CbdcJisrKazakhstanSettlement> findPageByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    );
}
