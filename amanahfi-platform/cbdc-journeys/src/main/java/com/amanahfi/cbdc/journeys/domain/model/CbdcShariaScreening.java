package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/**
 * CB-15: Sharia-compliant Digital Dirham screening enforcing riba-free and halal MCC/purpose rules.
 */
public record CbdcShariaScreening(
        String screeningId,
        String executionId,
        String senderWalletId,
        String receiverWalletId,
        String mcc,
        String purposeCode,
        String shariaBoardRuleId,
        Decision decision,
        BigInteger amountMinor,
        BigInteger sweptToDepositMinor,
        String currency,
        String idempotencyKey,
        String auditId,
        String eventId,
        String traceparent,
        String reqHash,
        String responseJson,
        Instant screenedAt
) {
    public enum Decision {
        COMPLIANT
    }

    public static CbdcShariaScreening evaluate(
            String screeningId,
            String senderWalletId,
            String receiverWalletId,
            String mcc,
            String purposeCode,
            String shariaBoardRuleId,
            BigInteger amountMinor,
            String currency,
            Set<String> prohibitedMccs,
            Set<String> prohibitedPurposes,
            Instant screenedAt
    ) {
        return createSettled(
                screeningId, null, senderWalletId, receiverWalletId, mcc, purposeCode, shariaBoardRuleId,
                amountMinor, BigInteger.ZERO, currency, prohibitedMccs, prohibitedPurposes,
                null, null, null, null, null, null, screenedAt
        );
    }

    public static CbdcShariaScreening createSettled(
            String screeningId,
            String executionId,
            String senderWalletId,
            String receiverWalletId,
            String mcc,
            String purposeCode,
            String shariaBoardRuleId,
            BigInteger amountMinor,
            BigInteger sweptToDepositMinor,
            String currency,
            Set<String> prohibitedMccs,
            Set<String> prohibitedPurposes,
            String idempotencyKey,
            String auditId,
            String eventId,
            String traceparent,
            String reqHash,
            String responseJson,
            Instant screenedAt
    ) {
        if (screeningId == null || screeningId.isBlank()
                || senderWalletId == null || senderWalletId.isBlank()
                || receiverWalletId == null || receiverWalletId.isBlank()
                || mcc == null || mcc.isBlank()
                || purposeCode == null || purposeCode.isBlank()
                || shariaBoardRuleId == null || shariaBoardRuleId.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "screeningId, senderWalletId, receiverWalletId, mcc, purposeCode, and shariaBoardRuleId are required");
        }
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Sharia transfer amountMinor must be positive");
        }
        if (senderWalletId.trim().equals(receiverWalletId.trim())) {
            throw new CbdcJourneyDeniedException(422, "same_wallet_not_allowed",
                    "Sender and receiver wallets must differ");
        }
        String normMcc = mcc.trim().toUpperCase();
        String normPurpose = purposeCode.trim().toUpperCase();
        if (prohibitedMccs != null && prohibitedMccs.contains(normMcc)) {
            throw new CbdcJourneyDeniedException(422, "sharia_compliance_violation",
                    "Merchant category code " + normMcc + " violates Sharia board rule " + shariaBoardRuleId);
        }
        if (prohibitedPurposes != null && prohibitedPurposes.contains(normPurpose)) {
            throw new CbdcJourneyDeniedException(422, "sharia_compliance_violation",
                    "Purpose " + normPurpose + " violates Sharia board riba/purpose rule " + shariaBoardRuleId);
        }
        Objects.requireNonNull(screenedAt, "screenedAt is required");
        return new CbdcShariaScreening(
                screeningId.trim(),
                executionId,
                senderWalletId.trim(),
                receiverWalletId.trim(),
                normMcc,
                normPurpose,
                shariaBoardRuleId.trim(),
                Decision.COMPLIANT,
                amountMinor,
                sweptToDepositMinor == null ? BigInteger.ZERO : sweptToDepositMinor,
                currency == null ? "AED" : currency.trim().toUpperCase(),
                idempotencyKey,
                auditId,
                eventId,
                traceparent,
                reqHash,
                responseJson,
                screenedAt
        );
    }
}
