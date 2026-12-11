package com.amanahfi.cbdc.journeys.application.iam;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessPolicy;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;
import com.amanahfi.cbdc.journeys.domain.iam.WalletOwnership;
import com.amanahfi.cbdc.journeys.domain.port.in.CbdcAuthorizationPort;
import com.amanahfi.cbdc.journeys.domain.port.out.CbdcWalletOwnershipPort;

import java.math.BigInteger;
import java.util.Optional;

/** Application service behind the authorization port: resolves ownership, then asks the local PDP. */
public class CbdcAuthorizationService implements CbdcAuthorizationPort {

    private final CbdcAccessPolicy policy;
    private final CbdcWalletOwnershipPort ownershipPort;

    public CbdcAuthorizationService(CbdcAccessPolicy policy, CbdcWalletOwnershipPort ownershipPort) {
        if (policy == null || ownershipPort == null) {
            throw new IllegalArgumentException("policy and ownershipPort are required");
        }
        this.policy = policy;
        this.ownershipPort = ownershipPort;
    }

    @Override
    public CbdcAccessDecision authorize(CbdcSubject subject, CbdcPermission permission, String walletId, BigInteger amountMinor) {
        Optional<WalletOwnership> ownership = Optional.empty();
        if (permission != CbdcPermission.OUTBOX_READ && walletId != null && !walletId.isBlank()) {
            ownership = ownershipPort.findByWalletId(walletId.trim());
        }
        return policy.decide(subject, permission, ownership, amountMinor);
    }

    @Override
    public void enforce(CbdcSubject subject, CbdcPermission permission, String walletId, BigInteger amountMinor) {
        CbdcAccessDecision decision = authorize(subject, permission, walletId, amountMinor);
        if (decision.allowed()) {
            return;
        }
        if (decision.stepUpRequired()) {
            throw new CbdcStepUpRequiredException(decision.reason(), policy.stepUpAcrValues());
        }
        throw new CbdcAccessDeniedException(decision.httpStatus(), decision.code(), decision.reason());
    }
}
