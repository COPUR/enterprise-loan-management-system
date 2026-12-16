package com.amanahfi.cbdc.journeys.domain.model;

import java.time.Instant;
import java.util.Set;

/**
 * CB-15: Authoritative merchant/acquirer Sharia classification attested by an operator or
 * compliance officer so transfer screening never trusts caller-asserted MCC/purpose values alone.
 */
public record CbdcShariaMerchantClassification(
        String walletId,
        String merchantId,
        String mcc,
        String purposeCode,
        String acquirerRef,
        String attestedBy,
        Instant updatedAt
) {
    public static CbdcShariaMerchantClassification create(
            String walletId,
            String merchantId,
            String mcc,
            String purposeCode,
            String acquirerRef,
            String attestedBy,
            Instant updatedAt
    ) {
        if (walletId == null || walletId.isBlank()
                || merchantId == null || merchantId.isBlank()
                || mcc == null || mcc.isBlank()
                || purposeCode == null || purposeCode.isBlank()
                || acquirerRef == null || acquirerRef.isBlank()
                || attestedBy == null || attestedBy.isBlank()) {
            throw new CbdcJourneyException(400, "invalid_request",
                    "walletId, merchantId, mcc, purposeCode, acquirerRef, and attestedBy are required");
        }
        if (updatedAt == null) {
            throw new CbdcJourneyException(400, "invalid_request", "updatedAt is required");
        }
        String normMcc = mcc.trim().toUpperCase();
        if (!normMcc.matches("^[A-Z0-9]{2,16}$")) {
            throw new CbdcJourneyException(400, "invalid_request", "Invalid MCC format");
        }
        return new CbdcShariaMerchantClassification(
                walletId.trim(),
                merchantId.trim(),
                normMcc,
                purposeCode.trim().toUpperCase(),
                acquirerRef.trim(),
                attestedBy.trim(),
                updatedAt
        );
    }

    /**
     * Screens the trusted acquirer classification first against prohibited rules, then ensures the
     * caller-declared classification matches the authoritative record so callers cannot mislabel
     * or bypass Sharia screening.
     */
    public CbdcShariaScreening verifyAndEvaluate(
            String screeningId,
            String senderWalletId,
            String declaredMcc,
            String declaredPurposeCode,
            String shariaBoardRuleId,
            java.math.BigInteger amountMinor,
            String currency,
            Set<String> prohibitedMccs,
            Set<String> prohibitedPurposes,
            Instant screenedAt
    ) {
        CbdcShariaScreening screened = CbdcShariaScreening.evaluate(
                screeningId, senderWalletId, walletId, mcc, purposeCode,
                shariaBoardRuleId, amountMinor, currency,
                prohibitedMccs, prohibitedPurposes, screenedAt
        );
        String normDeclaredMcc = declaredMcc == null ? "" : declaredMcc.trim().toUpperCase();
        String normDeclaredPurpose = declaredPurposeCode == null ? "" : declaredPurposeCode.trim().toUpperCase();
        if (!mcc.equals(normDeclaredMcc) || !purposeCode.equals(normDeclaredPurpose)) {
            throw new CbdcJourneyDeniedException(422, "sharia_classification_mismatch",
                    "Declared MCC/purposeCode does not match trusted acquirer classification for merchant " + merchantId);
        }
        return screened;
    }
}
