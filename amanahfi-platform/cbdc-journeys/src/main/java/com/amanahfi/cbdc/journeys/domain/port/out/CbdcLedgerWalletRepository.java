package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcLedgerWallet;
import java.util.List;
import java.util.Optional;

public interface CbdcLedgerWalletRepository {
    CbdcLedgerWallet save(CbdcLedgerWallet wallet);
    Optional<CbdcLedgerWallet> findByIdForUpdate(String walletId);
    Optional<CbdcLedgerWallet> findById(String walletId);
    List<CbdcLedgerWallet> findAll();
}
