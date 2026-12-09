package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.EnumSet;
import java.util.Set;

/** The authenticated caller as the PDP sees it: JWT sub, CBDC roles and the achieved assurance level (acr). */
public record CbdcSubject(String subject, Set<CbdcRole> roles, String acr) {

    public CbdcSubject {
        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException("subject (JWT sub) is required");
        }
        roles = (roles == null || roles.isEmpty()) ? Set.of() : Set.copyOf(EnumSet.copyOf(roles));
    }

    public boolean hasRole(CbdcRole role) {
        return roles.contains(role);
    }

    public boolean isPrivileged() {
        return roles.stream().anyMatch(CbdcRole::privileged);
    }

    public boolean hasAcrIn(Set<String> acceptedAcrValues) {
        return acr != null && acceptedAcrValues.contains(acr);
    }
}
