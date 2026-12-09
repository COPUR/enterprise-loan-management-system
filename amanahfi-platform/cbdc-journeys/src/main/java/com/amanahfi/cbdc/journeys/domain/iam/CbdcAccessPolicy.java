package com.amanahfi.cbdc.journeys.domain.iam;

import java.math.BigInteger;
import java.util.Optional;
import java.util.Set;

/**
 * Local policy decision point (PDP) for wallet and outbox access (ADR-019).
 * Pure function of the caller, the requested permission, the wallet ownership and the amount.
 */
public final class CbdcAccessPolicy {

    private final BigInteger stepUpThresholdMinor;
    private final Set<String> stepUpAcrValues;

    public CbdcAccessPolicy(BigInteger stepUpThresholdMinor, Set<String> stepUpAcrValues) {
        if (stepUpThresholdMinor == null || stepUpThresholdMinor.signum() < 0) {
            throw new IllegalArgumentException("stepUpThresholdMinor must be >= 0");
        }
        if (stepUpAcrValues == null || stepUpAcrValues.isEmpty()) {
            throw new IllegalArgumentException("at least one step-up acr value is required");
        }
        this.stepUpThresholdMinor = stepUpThresholdMinor;
        this.stepUpAcrValues = Set.copyOf(stepUpAcrValues);
    }

    public BigInteger stepUpThresholdMinor() {
        return stepUpThresholdMinor;
    }

    public Set<String> stepUpAcrValues() {
        return stepUpAcrValues;
    }

    public CbdcAccessDecision decide(
            CbdcSubject subject,
            CbdcPermission permission,
            Optional<WalletOwnership> ownership,
            BigInteger amountMinor
    ) {
        if (subject == null || permission == null) {
            throw new IllegalArgumentException("subject and permission are required");
        }
        Optional<WalletOwnership> owned = ownership == null ? Optional.empty() : ownership;
        if (!CbdcSegregationOfDuties.isCompliant(subject.roles())) {
            return CbdcAccessDecision.deny("sod_violation",
                    "identity holds conflicting roles: " + CbdcSegregationOfDuties.violations(subject.roles()));
        }
        if (permission == CbdcPermission.WALLET_TRANSFER && subject.isPrivileged()) {
            return CbdcAccessDecision.deny("sod_staff_cannot_move_funds", "staff roles can never move customer funds");
        }
        if (subject.isPrivileged() && !subject.hasAcrIn(stepUpAcrValues)) {
            return CbdcAccessDecision.stepUp("privileged roles require multi-factor authentication");
        }
        return switch (permission) {
            case OUTBOX_READ -> subject.hasRole(CbdcRole.CBDC_OPERATOR)
                    ? CbdcAccessDecision.allow()
                    : CbdcAccessDecision.deny("outbox_requires_operator", "only cbdc-operator may read the outbox");
            case WALLET_READ -> decideRead(subject, owned);
            case WALLET_TRANSFER -> decideTransfer(subject, owned, amountMinor);
        };
    }

    private CbdcAccessDecision decideRead(CbdcSubject subject, Optional<WalletOwnership> owned) {
        if (subject.hasRole(CbdcRole.CBDC_OPERATOR) || subject.hasRole(CbdcRole.CBDC_AUDITOR)) {
            return CbdcAccessDecision.allow();
        }
        if (!subject.hasRole(CbdcRole.WALLET_OWNER)) {
            return CbdcAccessDecision.deny("missing_role", "wallet-owner role required");
        }
        return isOwner(subject, owned) ? CbdcAccessDecision.allow() : walletDenied();
    }

    private CbdcAccessDecision decideTransfer(CbdcSubject subject, Optional<WalletOwnership> owned, BigInteger amountMinor) {
        if (!subject.hasRole(CbdcRole.WALLET_OWNER)) {
            return CbdcAccessDecision.deny("missing_role", "wallet-owner role required");
        }
        if (!isOwner(subject, owned)) {
            return walletDenied();
        }
        if (amountMinor == null || amountMinor.signum() <= 0) {
            return CbdcAccessDecision.deny("invalid_amount", "transfer amount must be positive");
        }
        if (amountMinor.compareTo(stepUpThresholdMinor) > 0 && !subject.hasAcrIn(stepUpAcrValues)) {
            return CbdcAccessDecision.stepUp("transfers above the step-up threshold require multi-factor authentication");
        }
        return CbdcAccessDecision.allow();
    }

    private static boolean isOwner(CbdcSubject subject, Optional<WalletOwnership> owned) {
        return owned.map(o -> o.isOwnedBy(subject.subject())).orElse(false);
    }

    /** Same answer for "not yours" and "does not exist" so wallet ids cannot be enumerated. */
    private static CbdcAccessDecision walletDenied() {
        return CbdcAccessDecision.deny("wallet_access_denied", "wallet not accessible for this subject");
    }
}
