package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Segregation-of-duties rules (ADR-019):
 * customers (wallet-owner) never hold a staff role, and staff hold at most one duty role
 * (operator, auditor or admin), so nobody can both run, audit and administer the platform.
 */
public final class CbdcSegregationOfDuties {

    private CbdcSegregationOfDuties() {
    }

    public static List<String> violations(Set<CbdcRole> roles) {
        List<String> out = new ArrayList<>();
        if (roles == null || roles.isEmpty()) {
            return out;
        }
        List<CbdcRole> staff = roles.stream().filter(CbdcRole::privileged).sorted().toList();
        if (roles.contains(CbdcRole.WALLET_OWNER) && !staff.isEmpty()) {
            out.add("wallet-owner cannot be combined with staff role(s) " + staff.stream().map(CbdcRole::claimName).toList());
        }
        if (staff.size() > 1) {
            out.add("staff may hold only one duty role, found " + staff.stream().map(CbdcRole::claimName).toList());
        }
        return out;
    }

    public static boolean isCompliant(Set<CbdcRole> roles) {
        return violations(roles).isEmpty();
    }
}
