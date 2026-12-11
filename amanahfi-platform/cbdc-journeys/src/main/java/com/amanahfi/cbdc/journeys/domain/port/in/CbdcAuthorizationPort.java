package com.amanahfi.cbdc.journeys.domain.port.in;

import com.amanahfi.cbdc.journeys.domain.iam.CbdcAccessDecision;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcPermission;
import com.amanahfi.cbdc.journeys.domain.iam.CbdcSubject;

import java.math.BigInteger;

/** The one authorization port every inbound adapter calls (ADR-019). */
public interface CbdcAuthorizationPort {

    CbdcAccessDecision authorize(CbdcSubject subject, CbdcPermission permission, String walletId, BigInteger amountMinor);

    /** Throws when the decision is not "allowed". */
    void enforce(CbdcSubject subject, CbdcPermission permission, String walletId, BigInteger amountMinor);
}
