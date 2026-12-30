package com.amanahfi.cbdc.journeys.jisrkz.domain.model;

import com.amanahfi.cbdc.journeys.jisrkz.domain.exception.CbdcJisrKazakhstanBusinessException;

import java.math.BigInteger;
import java.util.Set;

/**
 * Immutable domain value object representing the Jisr UAE–Kazakhstan multi-CBDC corridor
 * with CBUAE and the National Bank of Kazakhstan (NBK) as lead participants.
 */
public record CbdcJisrKazakhstanCorridor(
        String corridorId,
        String homeCentralBankCode,
        String leadParticipantCbCode,
        String sourceCurrency,
        String targetCurrency,
        long fxRateBps,
        Set<String> onboardedKazakhstanBanks
) {
    public static final String CORRIDOR_UAE_KZ = "UAE-KZ";
    public static final String HOME_CB_CBUAE = "CBUAE";
    public static final String LEAD_CB_NBK = "NBK";
    public static final String CURRENCY_AED = "AED";
    public static final String CURRENCY_KZT = "KZT";

    public CbdcJisrKazakhstanCorridor {
        if (corridorId == null || !CORRIDOR_UAE_KZ.equals(corridorId.trim().toUpperCase().replace('_', '-'))) {
            throw new IllegalArgumentException("corridorId must be UAE-KZ");
        }
        if (fxRateBps <= 0) {
            throw new IllegalArgumentException("fxRateBps must be positive");
        }
        corridorId = CORRIDOR_UAE_KZ;
        homeCentralBankCode = HOME_CB_CBUAE;
        leadParticipantCbCode = LEAD_CB_NBK;
        sourceCurrency = CURRENCY_AED;
        targetCurrency = CURRENCY_KZT;
        onboardedKazakhstanBanks = onboardedKazakhstanBanks == null
                ? Set.of()
                : Set.copyOf(onboardedKazakhstanBanks);
    }

    public static CbdcJisrKazakhstanCorridor uaeToKazakhstanNbk(long fxRateBps) {
        return uaeToKazakhstanNbk(fxRateBps, Set.of("KZ-HALYK-01", "KZ-KASPI-01", "KZ-FORTE-01"));
    }

    public static CbdcJisrKazakhstanCorridor uaeToKazakhstanNbk(
            long fxRateBps,
            Set<String> onboardedBanks
    ) {
        return new CbdcJisrKazakhstanCorridor(
                CORRIDOR_UAE_KZ,
                HOME_CB_CBUAE,
                LEAD_CB_NBK,
                CURRENCY_AED,
                CURRENCY_KZT,
                fxRateBps,
                onboardedBanks
        );
    }

    public void validateCorridorAndCurrencies(
            String requestedCorridorId,
            String requestedLeadCb,
            String requestedSourceCurrency,
            String requestedTargetCurrency
    ) throws CbdcJisrKazakhstanBusinessException {
        if (requestedCorridorId == null
                || !CORRIDOR_UAE_KZ.equals(requestedCorridorId.trim().toUpperCase().replace('_', '-'))) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_corridor_unsupported",
                    "Unsupported Jisr Kazakhstan corridor: " + requestedCorridorId
            );
        }
        if (requestedLeadCb == null || !LEAD_CB_NBK.equalsIgnoreCase(requestedLeadCb.trim())) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_lead_participant_invalid",
                    "Expected lead participant NBK for UAE-KZ corridor, got: " + requestedLeadCb
            );
        }
        if (requestedSourceCurrency == null || !CURRENCY_AED.equalsIgnoreCase(requestedSourceCurrency.trim())
                || requestedTargetCurrency == null || !CURRENCY_KZT.equalsIgnoreCase(requestedTargetCurrency.trim())) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_currency_pair_invalid",
                    "UAE-KZ corridor requires AED -> KZT currency pair"
            );
        }
    }

    public void assertCommercialBankOnboarded(String participantBankCode)
            throws CbdcJisrKazakhstanBusinessException {
        if (participantBankCode == null || participantBankCode.isBlank()
                || !onboardedKazakhstanBanks.contains(participantBankCode.trim().toUpperCase())) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_participant_not_onboarded",
                    "Kazakhstan commercial bank is not onboarded under NBK lead participant governance: "
                            + participantBankCode
            );
        }
    }

    /**
     * Converts AED minor units (fils, 10^-2) to KZT minor units (tiyn, 10^-2) using basis points (10,000 bps = 1.0000).
     */
    public BigInteger convertAedToKztMinor(BigInteger sourceAmountMinor)
            throws CbdcJisrKazakhstanBusinessException {
        if (sourceAmountMinor == null || sourceAmountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJisrKazakhstanBusinessException(
                    400,
                    "invalid_amount",
                    "sourceAmountMinor must be strictly positive"
            );
        }
        BigInteger converted = sourceAmountMinor
                .multiply(BigInteger.valueOf(fxRateBps))
                .divide(BigInteger.valueOf(10_000L));
        if (converted.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJisrKazakhstanBusinessException(
                    422,
                    "jisr_kz_converted_amount_too_small",
                    "Converted KZT tiyn amount must be positive"
            );
        }
        return converted;
    }
}
