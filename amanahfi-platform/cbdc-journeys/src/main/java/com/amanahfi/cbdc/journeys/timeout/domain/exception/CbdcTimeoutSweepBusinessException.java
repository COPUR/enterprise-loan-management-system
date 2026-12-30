package com.amanahfi.cbdc.journeys.timeout.domain.exception;

/**
 * Checked BIAN business exception for CBDC settlement timeout sweep-back and reconciliation.
 * Local transactions declare {@code rollbackFor = CbdcTimeoutSweepBusinessException.class}
 * while independent {@code REQUIRES_NEW} audit records survive rollbacks.
 */
public class CbdcTimeoutSweepBusinessException extends Exception {

    private final int httpStatus;
    private final String code;

    public CbdcTimeoutSweepBusinessException(int httpStatus, String code, String message) {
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
