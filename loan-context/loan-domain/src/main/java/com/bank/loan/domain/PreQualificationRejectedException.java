package com.bank.loan.domain;

/**
 * Domain exception raised when a customer fails LN-11 pre-qualification eligibility rules.
 */
public class PreQualificationRejectedException extends RuntimeException {

    public PreQualificationRejectedException(String message) {
        super(message);
    }
}
