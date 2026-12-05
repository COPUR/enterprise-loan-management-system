package com.amanahfi.payments.cbdc.domain;

public class CbdcMvpException extends RuntimeException {

    private final String code;

    public CbdcMvpException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
