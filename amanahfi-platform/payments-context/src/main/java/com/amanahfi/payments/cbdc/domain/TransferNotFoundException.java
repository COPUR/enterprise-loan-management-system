package com.amanahfi.payments.cbdc.domain;

public class TransferNotFoundException extends CbdcMvpException {

    public TransferNotFoundException(String transferId) {
        super("TRANSFER_NOT_FOUND", "CBDC transfer not found: " + transferId);
    }
}
