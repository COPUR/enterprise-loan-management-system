package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;

import java.util.List;

public interface CbdcLedgerEntryRepository {
    CbdcLedgerEntry save(CbdcLedgerEntry entry);

    List<CbdcLedgerEntry> findByWalletIdOrderByOccurredAtDesc(String walletId);
}
