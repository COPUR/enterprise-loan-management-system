package com.amanahfi.cbdc.journeys.rtgs.domain.exception;

/**
 * Checked business exception for ELMS-103 CBUAE Montran next-generation RTGS mint/burn & high-value settlement invariants.
 * Triggers explicit transaction rollback via {@code rollbackFor = CbdcRtgsBusinessException.class}.
 */
public class CbdcRtgsBusinessException extends Exception {

    private final int httpStatus;
    private final String code;

    public CbdcRtgsBusinessException(int httpStatus, String code, String message) {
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
