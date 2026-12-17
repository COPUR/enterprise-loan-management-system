package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;

/**
 * Controlled-anonymity / threshold-traceable privacy payment record (CB-14).
 */
public record CbdcPrivacyPaymentRecord(
        String transferId,
        String executionId,
        String payerWalletId,
        String payeeWalletId,
        String payerAlias,
        String payeeAlias,
        String idempotencyKey,
        DisclosureLevel disclosureLevel,
        boolean identityDisclosed,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        BigInteger smallValueThresholdMinor,
        String currency,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant occurredAt
) {
    public enum DisclosureLevel {
        CONTROLLED_ANONYMOUS,
        FULL_IDENTITY
    }

    public static CbdcPrivacyPaymentRecord create(
            String transferId,
            String executionId,
            String payerWalletId,
            String payeeWalletId,
            String idempotencyKey,
            BigInteger amountMinor,
            String currency,
            BigInteger smallValueThresholdMinor,
            String auditId,
            String eventId,
            String traceparent,
            String reqHash,
            String responseJson,
            Instant occurredAt
    ) {
        return create(transferId, executionId, payerWalletId, payeeWalletId, idempotencyKey,
                amountMinor, BigInteger.ZERO, currency, smallValueThresholdMinor,
                auditId, eventId, traceparent, reqHash, responseJson, occurredAt);
    }

    public static CbdcPrivacyPaymentRecord create(
            String transferId,
            String executionId,
            String payerWalletId,
            String payeeWalletId,
            String idempotencyKey,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            String currency,
            BigInteger smallValueThresholdMinor,
            String auditId,
            String eventId,
            String traceparent,
            String reqHash,
            String responseJson,
            Instant occurredAt
    ) {
        Objects.requireNonNull(amountMinor, "amountMinor is required");
        Objects.requireNonNull(smallValueThresholdMinor, "smallValueThresholdMinor is required");
        boolean disclose = amountMinor.compareTo(smallValueThresholdMinor) > 0;
        DisclosureLevel level = disclose ? DisclosureLevel.FULL_IDENTITY : DisclosureLevel.CONTROLLED_ANONYMOUS;
        String payerAlias = aliasFor("PAYER", transferId, payerWalletId);
        String payeeAlias = aliasFor("PAYEE", transferId, payeeWalletId);
        return new CbdcPrivacyPaymentRecord(
                transferId,
                executionId,
                payerWalletId,
                payeeWalletId,
                payerAlias,
                payeeAlias,
                idempotencyKey,
                level,
                disclose,
                amountMinor,
                sweptToDepositMinor == null ? BigInteger.ZERO : sweptToDepositMinor,
                smallValueThresholdMinor,
                currency,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                occurredAt
        );
    }

    public static String aliasFor(String role, String transferId, String walletId) {
        return "pseudo-" + CbdcTraceparentSupport.sha256Hex(role + ":" + transferId + ":" + walletId).substring(0, 16);
    }

    public String regulatorPayerWalletId() {
        return identityDisclosed ? payerWalletId : null;
    }

    public String regulatorPayeeWalletId() {
        return identityDisclosed ? payeeWalletId : null;
    }
}
