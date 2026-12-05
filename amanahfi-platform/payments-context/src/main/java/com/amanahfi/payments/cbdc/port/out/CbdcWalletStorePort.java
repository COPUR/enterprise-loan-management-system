package com.amanahfi.payments.cbdc.port.out;

import com.amanahfi.payments.cbdc.domain.CbdcWallet;

import java.util.Optional;

public interface CbdcWalletStorePort {

    CbdcWallet saveAndFlush(CbdcWallet wallet);

    Optional<CbdcWallet> findById(String walletId);

    Optional<CbdcWallet> findByIdForUpdate(String walletId);

    boolean existsById(String walletId);
}
