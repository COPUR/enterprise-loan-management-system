package com.amanahfi.payments.cbdc.domain;

public class InvalidCbdcAmountException extends CbdcMvpException {

    public InvalidCbdcAmountException(String message) {
        super("INVALID_CBDC_AMOUNT", message);
    }
}
