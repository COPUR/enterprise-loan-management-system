package com.amanahfi.cbdc.journeys.domain.iam;

/** Fine-grained permissions; scopes equal the Keycloak Authorization Services scopes on cbdc-wallet-api. */
public enum CbdcPermission {
    WALLET_READ("wallet:read"),
    WALLET_TRANSFER("wallet:transfer"),
    OUTBOX_READ("outbox:read");

    private final String scope;

    CbdcPermission(String scope) {
        this.scope = scope;
    }

    public String scope() {
        return scope;
    }
}
