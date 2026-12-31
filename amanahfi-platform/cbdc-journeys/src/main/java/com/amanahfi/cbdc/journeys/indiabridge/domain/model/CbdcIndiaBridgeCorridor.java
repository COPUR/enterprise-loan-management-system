package com.amanahfi.cbdc.journeys.indiabridge.domain.model;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable domain value object representing the UAE-India bilateral CBDC bridge PoC corridor
 * between CBUAE (Digital Dirham AED) and the Reserve Bank of India (RBI, Digital Rupee e-INR / INR).
 */
public record CbdcIndiaBridgeCorridor(
        String corridorId,
        String homeCentralBankCode,
        String partnerCentralBankCode,
        String sourceCurrency,
        String targetCurrency,
        long fxRateBps,
        Set<String> onboardedIndiaBanks
) {
    public static final String CORRIDOR_UAE_IN = "UAE-IN";
    public static final String HOME_CB_CBUAE = "CBUAE";
    public static final String PARTNER_CB_RBI = "RBI";
    public static final String CURRENCY_AED = "AED";
    public static final String CURRENCY_INR = "INR";

    public CbdcIndiaBridgeCorridor {
        if (corridorId == null || !CORRIDOR_UAE_IN.equals(corridorId.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new IllegalArgumentException("corridorId must be UAE-IN");
        }
        if (fxRateBps <= 0) {
            throw new IllegalArgumentException("fxRateBps must be positive");
        }
        corridorId = CORRIDOR_UAE_IN;
        homeCentralBankCode = HOME_CB_CBUAE;
        partnerCentralBankCode = PARTNER_CB_RBI;
        sourceCurrency = CURRENCY_AED;
        targetCurrency = CURRENCY_INR;
        onboardedIndiaBanks = onboardedIndiaBanks == null
                ? Set.of()
                : Set.copyOf(onboardedIndiaBanks);
    }

    public static CbdcIndiaBridgeCorridor uaeToIndiaRbi(long fxRateBps) {
        return uaeToIndiaRbi(fxRateBps, Set.of("IN-SBI-01", "IN-HDFC-01", "IN-ICICI-01"));
    }

    public static CbdcIndiaBridgeCorridor uaeToIndiaRbi(
            long fxRateBps,
            Set<String> onboardedBanks
    ) {
        return new CbdcIndiaBridgeCorridor(
                CORRIDOR_UAE_IN,
                HOME_CB_CBUAE,
                PARTNER_CB_RBI,
                CURRENCY_AED,
                CURRENCY_INR,
                fxRateBps,
                onboardedBanks
        );
    }

    public void validateCorridorAndCurrencies(
            String requestedCorridorId,
            String requestedPartnerCb,
            String requestedSourceCurrency,
            String requestedTargetCurrency
    ) throws CbdcIndiaBridgeBusinessException {
        if (requestedCorridorId == null
                || !CORRIDOR_UAE_IN.equals(requestedCorridorId.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_corridor_unsupported",
                    "Unsupported UAE-India bilateral CBDC corridor: " + requestedCorridorId
            );
        }
        if (requestedPartnerCb == null || !PARTNER_CB_RBI.equalsIgnoreCase(requestedPartnerCb.trim())) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_partner_cb_invalid",
                    "Expected partner central bank RBI for UAE-IN corridor, got: " + requestedPartnerCb
            );
        }
        if (requestedSourceCurrency == null || !CURRENCY_AED.equalsIgnoreCase(requestedSourceCurrency.trim())
                || requestedTargetCurrency == null || !CURRENCY_INR.equalsIgnoreCase(requestedTargetCurrency.trim())) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_currency_pair_invalid",
                    "UAE-IN bilateral CBDC corridor requires AED -> INR currency pair"
            );
        }
    }

    public void assertCommercialBankOnboarded(String participantBankCode)
            throws CbdcIndiaBridgeBusinessException {
        if (participantBankCode == null || participantBankCode.isBlank()
                || !onboardedIndiaBanks.contains(participantBankCode.trim().toUpperCase(Locale.ROOT))) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_participant_not_onboarded",
                    "India commercial bank is not onboarded in the RBI bilateral CBDC bridge PoC: "
                            + participantBankCode
            );
        }
    }

    /**
     * Converts AED minor units (fils, 10^-2) to INR minor units (paise, 10^-2) using basis points (10,000 bps = 1.0000).
     */
    public BigInteger convertAedToInrMinor(BigInteger sourceAmountMinor)
            throws CbdcIndiaBridgeBusinessException {
        if (sourceAmountMinor == null || sourceAmountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcIndiaBridgeBusinessException(
                    400,
                    "invalid_amount",
                    "sourceAmountMinor must be strictly positive"
            );
        }
        BigInteger converted = sourceAmountMinor
                .multiply(BigInteger.valueOf(fxRateBps))
                .divide(BigInteger.valueOf(10_000L));
        if (converted.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_converted_amount_too_small",
                    "Converted INR paise amount must be positive"
            );
        }
        return converted;
    }

    public CbdcIndiaBridgeFxQuote issueFxQuote(
            String quoteId,
            BigInteger sourceAmountMinor,
            Instant quotedAt,
            long ttlSeconds
    ) throws CbdcIndiaBridgeBusinessException {
        if (quoteId == null || quoteId.isBlank()) {
            throw new CbdcIndiaBridgeBusinessException(400, "invalid_quote_id", "quoteId is required");
        }
        if (ttlSeconds <= 0) {
            throw new CbdcIndiaBridgeBusinessException(400, "invalid_quote_ttl", "ttlSeconds must be positive");
        }
        BigInteger targetInrMinor = convertAedToInrMinor(sourceAmountMinor);
        return new CbdcIndiaBridgeFxQuote(
                quoteId.trim(),
                corridorId,
                sourceCurrency,
                targetCurrency,
                sourceAmountMinor,
                fxRateBps,
                targetInrMinor,
                quotedAt,
                quotedAt.plusSeconds(ttlSeconds)
        );
    }
}
