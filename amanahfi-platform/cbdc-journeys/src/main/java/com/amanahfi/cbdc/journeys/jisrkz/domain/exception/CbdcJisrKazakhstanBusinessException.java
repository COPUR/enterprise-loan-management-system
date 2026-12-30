package com.amanahfi.cbdc.journeys.jisrkz.domain.exception;

/**
 * Checked BIAN business exception for the Jisr Kazakhstan (NBK lead participant) Payment Execution Control Record.
 * Transactions touching Jisr Kazakhstan settlements declare {@code rollbackFor = CbdcJisrKazakhstanBusinessException.class}
 * so checked business rule violations roll back atomically while REQUIRES_NEW audits survive.
 */
public class CbdcJisrKazakhstanBusinessException extends Exception {

    private final int httpStatus;
    private final String code;

    public CbdcJisrKazakhstanBusinessException(int httpStatus, String code, String message) {
        super(message);
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }
}
