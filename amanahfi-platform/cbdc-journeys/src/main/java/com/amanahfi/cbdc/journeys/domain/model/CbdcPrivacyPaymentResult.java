package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;

public record CbdcPrivacyPaymentResult(
        String transferId,
        String executionId,
        String payerAlias,
        String payeeAlias,
        CbdcPrivacyPaymentRecord.DisclosureLevel disclosureLevel,
        boolean identityDisclosed,
        BigInteger smallValueThresholdMinor,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger sourceBalanceAfterMinor,
        BigInteger targetBalanceAfterMinor,
        String currency,
        String auditId,
        String eventId,
        String traceparent,
        boolean idempotentReplay,
        Instant occurredAt
) {
    public CbdcPrivacyPaymentResult asReplay() {
        return new CbdcPrivacyPaymentResult(
                transferId, executionId, payerAlias, payeeAlias, disclosureLevel,
                identityDisclosed, smallValueThresholdMinor, amountMinor, sweptToDepositMinor,
                sourceBalanceAfterMinor, targetBalanceAfterMinor, currency, auditId,
                eventId, traceparent, true, occurredAt
        );
    }
}
