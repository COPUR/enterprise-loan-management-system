package com.amanahfi.payments.cbdc.domain;

public class WalletFrozenException extends CbdcMvpException {

    public WalletFrozenException(String walletId) {
        super("WALLET_FROZEN", "CBDC wallet is frozen and cannot send or receive funds: " + walletId);
    }
}
