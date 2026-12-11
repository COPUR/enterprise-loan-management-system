package com.amanahfi.cbdc.journeys.domain.iam;

import java.util.Set;

/**
 * Four-eyes control for role grants: a different, MFA-authenticated cbdc-admin approves,
 * nobody grants a role to themselves, and the resulting role set must satisfy segregation of duties.
 */
public final class FourEyesRoleGrantPolicy {

    private final Set<String> mfaAcrValues;

    public FourEyesRoleGrantPolicy(Set<String> mfaAcrValues) {
        if (mfaAcrValues == null || mfaAcrValues.isEmpty()) {
            throw new IllegalArgumentException("at least one MFA acr value is required");
        }
        this.mfaAcrValues = Set.copyOf(mfaAcrValues);
    }

    public CbdcAccessDecision approve(CbdcRoleGrantRequest request, CbdcSubject approver) {
        if (request == null || approver == null) {
            throw new IllegalArgumentException("request and approver are required");
        }
        if (request.granteeSubject().equals(request.requesterSubject())
                || request.granteeSubject().equals(approver.subject())) {
            return CbdcAccessDecision.deny("self_grant_forbidden", "nobody may grant or approve a role for themselves");
        }
        if (approver.subject().equals(request.requesterSubject())) {
            return CbdcAccessDecision.deny("four_eyes_same_person", "approver must differ from requester");
        }
        if (!approver.hasRole(CbdcRole.CBDC_ADMIN)) {
            return CbdcAccessDecision.deny("approver_not_admin", "only cbdc-admin may approve role grants");
        }
        if (!approver.hasAcrIn(mfaAcrValues)) {
            return CbdcAccessDecision.stepUp("role grant approval requires multi-factor authentication");
        }
        if (!CbdcSegregationOfDuties.isCompliant(request.resultingRoles())) {
            return CbdcAccessDecision.deny("sod_violation",
                    "grant would break segregation of duties: " + CbdcSegregationOfDuties.violations(request.resultingRoles()));
        }
        return CbdcAccessDecision.allow();
    }
}
