package com.amanahfi.payments.cbdc.domain;

public class InsufficientWalletBalanceException extends CbdcMvpException {

    public InsufficientWalletBalanceException(String walletId) {
        super("INSUFFICIENT_BALANCE", "Wallet lacks sufficient Digital Dirham balance: " + walletId);
    }
}
