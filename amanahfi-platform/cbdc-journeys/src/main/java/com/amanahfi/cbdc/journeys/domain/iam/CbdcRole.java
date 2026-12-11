package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.Arrays;
import java.util.Optional;

/** Duty roles of the CBDC realm (ADR-019). Names equal the Keycloak realm/client role names. */
public enum CbdcRole {
    WALLET_OWNER("wallet-owner", false),
    CBDC_OPERATOR("cbdc-operator", true),
    CBDC_AUDITOR("cbdc-auditor", true),
    CBDC_ADMIN("cbdc-admin", true);

    private final String claimName;
    private final boolean privileged;

    CbdcRole(String claimName, boolean privileged) {
        this.claimName = claimName;
        this.privileged = privileged;
    }

    public String claimName() {
        return claimName;
    }

    /** Privileged (staff) roles always require MFA and can never move funds. */
    public boolean privileged() {
        return privileged;
    }

    public String authority() {
        return "ROLE_" + claimName;
    }

    public static Optional<CbdcRole> fromClaim(String claim) {
        if (claim == null) {
            return Optional.empty();
        }
        return Arrays.stream(values()).filter(r -> r.claimName.equals(claim)).findFirst();
    }
}
