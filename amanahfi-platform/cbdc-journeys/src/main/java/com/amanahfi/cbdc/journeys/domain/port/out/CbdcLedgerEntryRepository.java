package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.LedgerSupplyRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerEntry;

import java.util.Collection;
import java.util.List;

public interface CbdcLedgerEntryRepository {
    CbdcLedgerEntry save(CbdcLedgerEntry entry);

    List<CbdcLedgerEntry> findByWalletIdOrderByOccurredAtDesc(String walletId);

    List<CbdcLedgerEntry> findByWalletIdAndEntryTypeInOrderByOccurredAtDesc(
            String walletId, Collection<CbdcLedgerEntry.EntryType> entryTypes);

    LedgerSupplyRow summarizeSupply();
}
