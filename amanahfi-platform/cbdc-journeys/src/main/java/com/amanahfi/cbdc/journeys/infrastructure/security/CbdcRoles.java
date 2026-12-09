package com.amanahfi.cbdc.journeys.infrastructure.security;

/**
 * Keycloak-compatible role names for the CBDC journeys service. Roles are read from
 * {@code realm_access.roles} and {@code resource_access.<client>.roles} and exposed to Spring
 * Security as {@code ROLE_<name>} authorities.
 */
public final class CbdcRoles {

    /** Holder of a Digital Dirham wallet; may transfer only from wallets bound to its own {@code sub}. */
    public static final String WALLET_OWNER = "wallet-owner";
    /** Back-office operator; may read the transactional outbox and any transfer status. */
    public static final String CBDC_OPERATOR = "cbdc-operator";

    private static final String AUTHORITY_PREFIX = "ROLE_";

    private CbdcRoles() {
    }

    public static String authority(String role) {
        return AUTHORITY_PREFIX + role;
    }
}
