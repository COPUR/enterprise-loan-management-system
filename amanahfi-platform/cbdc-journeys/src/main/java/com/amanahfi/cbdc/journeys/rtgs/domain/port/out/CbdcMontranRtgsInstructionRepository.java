package com.amanahfi.cbdc.journeys.rtgs.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcAuditDecision;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;
import com.amanahfi.cbdc.journeys.domain.model.CbdcOutboxEvent;
import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsInstruction;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface CbdcMontranRtgsInstructionRepository {

    CbdcRtgsInstruction save(CbdcRtgsInstruction instruction);

    void insertAuditAppendOnly(CbdcAuditDecision decision);

    void insertLedgerEntryAppendOnly(CbdcLedgerEntry entry);

    void insertOutboxAppendOnly(CbdcOutboxEvent event);

    Optional<CbdcRtgsInstruction> findById(String instructionId);

    Optional<CbdcRtgsInstruction> findByPlatformAndIdempotencyKey(String platformCode, String idempotencyKey);

    List<CbdcRtgsInstruction> findPageByPlatform(
            String platformCode,
            Instant cursorCreatedAt,
            String cursorInstructionId,
            int limit
    );
}
