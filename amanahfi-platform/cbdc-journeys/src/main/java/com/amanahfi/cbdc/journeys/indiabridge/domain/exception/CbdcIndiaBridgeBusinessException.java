package com.amanahfi.cbdc.journeys.indiabridge.domain.exception;

/**
 * Checked business exception for ELMS-64 UAE-India bilateral CBDC bridge PoC invariants.
 * Triggers explicit transaction rollback via {@code rollbackFor = CbdcIndiaBridgeBusinessException.class}.
 */
public class CbdcIndiaBridgeBusinessException extends Exception {

    private final int httpStatus;
    private final String code;

    public CbdcIndiaBridgeBusinessException(int httpStatus, String code, String message) {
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
