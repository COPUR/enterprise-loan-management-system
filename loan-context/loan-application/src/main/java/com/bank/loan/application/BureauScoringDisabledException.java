package com.bank.loan.application;

/**
 * Exception raised when the LN-10 bureau scoring kill-switch feature flag is disabled.
 */
public class BureauScoringDisabledException extends RuntimeException {

    public BureauScoringDisabledException(String message) {
        super(message);
    }

    public static BureauScoringDisabledException killSwitchEngaged() {
        return new BureauScoringDisabledException(
            "Fail-closed: LN-10 bureau scoring feature flag is disabled");
    }
}
