package com.amanahfi.payments.cbdc.domain;

public class WalletNotFoundException extends CbdcMvpException {

    public WalletNotFoundException(String walletId) {
        super("WALLET_NOT_FOUND", "CBDC wallet not found: " + walletId);
    }
}
