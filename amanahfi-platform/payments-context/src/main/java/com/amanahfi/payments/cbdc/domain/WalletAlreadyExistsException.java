package com.amanahfi.payments.cbdc.domain;

public class WalletAlreadyExistsException extends CbdcMvpException {

    public WalletAlreadyExistsException(String message) {
        super("WALLET_CONFLICT", message);
    }
}
