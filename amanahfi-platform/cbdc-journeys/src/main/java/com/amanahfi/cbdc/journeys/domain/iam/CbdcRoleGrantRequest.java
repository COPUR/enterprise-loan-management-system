package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.EnumSet;
import java.util.Set;

/** A pending request to grant a CBDC role; must be approved by a second administrator (four-eyes). */
public record CbdcRoleGrantRequest(
        String requestId,
        String requesterSubject,
        String granteeSubject,
        CbdcRole role,
        Set<CbdcRole> granteeCurrentRoles
) {
    public CbdcRoleGrantRequest {
        if (requestId == null || requestId.isBlank()
                || requesterSubject == null || requesterSubject.isBlank()
                || granteeSubject == null || granteeSubject.isBlank()) {
            throw new IllegalArgumentException("requestId, requester and grantee are required");
        }
        if (role == null) {
            throw new IllegalArgumentException("role is required");
        }
        granteeCurrentRoles = (granteeCurrentRoles == null || granteeCurrentRoles.isEmpty())
                ? Set.of() : Set.copyOf(granteeCurrentRoles);
    }

    public Set<CbdcRole> resultingRoles() {
        EnumSet<CbdcRole> out = EnumSet.of(role);
        out.addAll(granteeCurrentRoles);
        return Set.copyOf(out);
    }
}
