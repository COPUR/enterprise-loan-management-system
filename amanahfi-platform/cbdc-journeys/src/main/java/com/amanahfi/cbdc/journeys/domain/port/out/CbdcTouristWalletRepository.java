package com.amanahfi.cbdc.journeys.domain.port.out;

import com.amanahfi.cbdc.journeys.domain.model.CbdcTouristWallet;

import java.util.Optional;

public interface CbdcTouristWalletRepository {
    Optional<CbdcTouristWallet> findByWalletId(String walletId);
    Optional<CbdcTouristWallet> findByWalletIdForUpdate(String walletId);
    CbdcTouristWallet save(CbdcTouristWallet wallet);
}
