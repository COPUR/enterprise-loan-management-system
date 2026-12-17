package com.bank.loan.application;

/**
 * Exception raised when LN-10 bureau scoring is requested without active customer consent.
 */
public class BureauConsentRequiredException extends RuntimeException {

    public BureauConsentRequiredException(String message) {
        super(message);
    }

    public static BureauConsentRequiredException forCustomer(String customerId, String consentReference) {
        return new BureauConsentRequiredException(
            "Fail-closed: active customer consent is required before bureau scoring for customer "
                + customerId + " (reference: " + consentReference + ")");
    }
}
