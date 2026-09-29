package com.enterprise.openfinance.paymentinitiation.domain.exception;

/**
 * A business rejection: the payment's state does not allow execution (it is pending or rejected).
 * Time cannot make it executable, so consumers must not retry it blindly (HLD 14.1). The message
 * may name the status but never an identifier.
 */
public class PaymentNotExecutableException extends RuntimeException {

    public PaymentNotExecutableException(String message) {
        super(message);
    }
}
