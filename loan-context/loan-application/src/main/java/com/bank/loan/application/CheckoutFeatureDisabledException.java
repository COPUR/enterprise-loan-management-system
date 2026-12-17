package com.bank.loan.application;

/**
 * Exception thrown when checkout loan origination is disabled by feature flag kill switch.
 */
public class CheckoutFeatureDisabledException extends RuntimeException {
    public CheckoutFeatureDisabledException(String message) {
        super(message);
    }
}
