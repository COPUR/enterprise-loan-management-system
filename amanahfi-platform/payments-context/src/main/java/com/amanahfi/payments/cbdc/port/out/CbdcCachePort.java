package com.amanahfi.payments.cbdc.port.out;

import com.amanahfi.payments.cbdc.domain.CbdcTransfer;
import com.amanahfi.payments.cbdc.domain.CbdcWallet;

import java.util.Optional;

public interface CbdcCachePort {

    void putWallet(CbdcWallet wallet);

    Optional<CbdcWallet> getWallet(String walletId);

    void putTransfer(CbdcTransfer transfer);

    Optional<CbdcTransfer> getTransferByIdempotencyKey(String idempotencyKey);
}
