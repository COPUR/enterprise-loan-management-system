package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcDashboardSummary.WalletAggregateRow;
import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import java.time.LocalDate;
import java.util.Optional;

public interface CbdcLedgerWalletRepository {
    CbdcLedgerWallet save(CbdcLedgerWallet wallet);
    Optional<CbdcLedgerWallet> findByIdForUpdate(String walletId);
    Optional<CbdcLedgerWallet> findById(String walletId);
    WalletAggregateRow summarizeWallets(LocalDate utcDate);
}
