package com.amanahfi.cbdc.journeys.indiabridge.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgeSettlement;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CbdcIndiaBridgeSettlementRepository {

    CbdcIndiaBridgeSettlement save(CbdcIndiaBridgeSettlement settlement);

    void insertAuditAppendOnly(CbdcAuditDecision decision);

    void insertLedgerEntryAppendOnly(CbdcLedgerEntry entry);

    void insertOutboxAppendOnly(CbdcOutboxEvent event);

    Optional<CbdcIndiaBridgeSettlement> findById(String settlementId);

    Optional<CbdcIndiaBridgeSettlement> findByCorridorAndIdempotencyKey(String corridorId, String idempotencyKey);

    List<CbdcIndiaBridgeSettlement> findPageByCorridor(
            String corridorId,
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    );
}
