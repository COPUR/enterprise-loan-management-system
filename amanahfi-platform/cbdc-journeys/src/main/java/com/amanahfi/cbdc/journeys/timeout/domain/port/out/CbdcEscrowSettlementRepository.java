package com.amanahfi.cbdc.journeys.timeout.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.timeout.domain.model.CbdcEscrowSettlement;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CbdcEscrowSettlementRepository {

    CbdcEscrowSettlement save(CbdcEscrowSettlement settlement);

    void insertAuditAppendOnly(CbdcAuditDecision decision);

    void insertLedgerEntryAppendOnly(CbdcLedgerEntry entry);

    void insertOutboxAppendOnly(CbdcOutboxEvent event);

    Optional<CbdcEscrowSettlement> findById(String settlementId);

    Optional<CbdcEscrowSettlement> findBySourceWalletAndIdempotencyKey(
            String sourceWalletId,
            String idempotencyKey
    );

    List<CbdcEscrowSettlement> findExpiredBooked(Instant now, int limit);

    List<CbdcEscrowSettlement> findRecentPage(
            Instant cursorCreatedAt,
            String cursorSettlementId,
            int limit
    );
}
