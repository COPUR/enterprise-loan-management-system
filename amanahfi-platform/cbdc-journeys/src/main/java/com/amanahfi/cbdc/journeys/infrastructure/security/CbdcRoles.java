package com.amanahfi.cbdc.journeys.infrastructure.security;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Keycloak-compatible role names for the CBDC journeys service. Roles are read from
 * {@code realm_access.roles} and {@code resource_access.<client>.roles} and exposed to Spring
 * Security as {@code ROLE_<name>} authorities.
 */
public final class CbdcRoles {

    /** Holder of a Digital Dirham wallet; may transfer only from wallets bound to its own {@code sub}. */
    public static final String WALLET_OWNER = "wallet-owner";
    /** Back-office operator; may read the transactional outbox and initiate bilateral settlements. */
    public static final String CBDC_OPERATOR = "cbdc-operator";
    /** Compliance officer; sole authority permitted to approve or reject sanctions and HITL holds. */
    public static final String CBDC_COMPLIANCE_OFFICER = "cbdc-compliance-officer";

    private static final String AUTHORITY_PREFIX = "ROLE_";

    private CbdcRoles() {
    }

    public static String authority(String role) {
        return AUTHORITY_PREFIX + role;
    }

    /**
     * Maps a role claim from a verified token to its fixed Spring authority. Only the roles this
     * service knows are granted; every other claim value is dropped, so token content is never
     * copied into an authority name (least privilege; CodeQL java/user-controlled-bypass).
     */
    public static Optional<String> grantedAuthorityFor(String claimRole) {
        if (claimRole == null) {
            return Optional.empty();
        }
        return switch (claimRole) {
            case WALLET_OWNER -> Optional.of(authority(WALLET_OWNER));
            case CBDC_OPERATOR -> Optional.of(authority(CBDC_OPERATOR));
            case CBDC_COMPLIANCE_OFFICER -> Optional.of(authority(CBDC_COMPLIANCE_OFFICER));
            default -> Optional.empty();
        };
    }

    /** Known-role authorities for the given claim roles, in input order. */
    public static List<String> grantedAuthoritiesFor(Collection<String> claimRoles) {
        List<String> granted = new ArrayList<>();
        if (claimRoles != null) {
            for (String claimRole : claimRoles) {
                grantedAuthorityFor(claimRole).ifPresent(granted::add);
            }
        }
        return List.copyOf(granted);
    }
}
