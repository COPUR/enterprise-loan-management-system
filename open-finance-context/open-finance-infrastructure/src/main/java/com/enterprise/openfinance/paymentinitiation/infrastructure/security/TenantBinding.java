package com.enterprise.openfinance.paymentinitiation.infrastructure.security;

import java.util.regex.Pattern;

/**
 * The tenant this deployment serves, taken from configuration and never from the caller. A client
 * may assert a tenant only to have it checked; the outbox, logs and Kafka headers use this value.
 * The pattern fits event_outbox.tenant_id (VARCHAR(120)) and cannot carry PII.
 */
public final class TenantBinding {

    private static final Pattern TENANT_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,120}$");

    private final String tenantId;

    public TenantBinding(String tenantId) {
        if (tenantId == null || !TENANT_ID.matcher(tenantId).matches()) {
            throw new IllegalStateException(
                    "open-finance.tenant.id must match " + TENANT_ID.pattern());
        }
        this.tenantId = tenantId;
    }

    public String tenantId() {
        return tenantId;
    }

    /**
     * An absent assertion ({@code null}) is allowed. A present value is accepted only if it equals
     * the bound tenant exactly (XD-08(6)): empty, blank, padded or differently cased values are
     * rejected, and nothing is trimmed.
     */
    public void requireMatches(String assertedTenantId) {
        if (assertedTenantId != null && !tenantId.equals(assertedTenantId)) {
            throw new TenantBindingViolationException();
        }
    }
}
