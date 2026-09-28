package com.enterprise.openfinance.paymentinitiation.infrastructure.security;

/**
 * A caller asserted a tenant other than the one this deployment is bound to. The message is fixed
 * so neither the asserted nor the bound tenant is ever echoed.
 */
public class TenantBindingViolationException extends RuntimeException {

    public static final String MESSAGE = "Tenant context mismatch";

    public TenantBindingViolationException() {
        super(MESSAGE);
    }
}
