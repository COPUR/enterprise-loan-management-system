package com.amanahfi.cbdc.journeys.rtgs.domain.model;

import com.amanahfi.cbdc.journeys.rtgs.domain.exception.CbdcRtgsBusinessException;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable domain value object for the CBUAE next-generation Montran RTGS wholesale liquidity & DD-01 mint/burn rail.
 */
public record CbdcRtgsLiquidityRail(
        String platformCode,
        String centralBankCode,
        String currency,
        String iso20022MessageType,
        BigInteger maxSingleOperationMinor,
        Set<String> onboardedLfiBics
) {
    public static final String PLATFORM_CBUAE_MONTRAN = "CBUAE-MONTRAN-RTGS";
    public static final String CENTRAL_BANK_CBUAE = "CBUAE";
    public static final String CURRENCY_AED = "AED";
    public static final String ISO_PACS_009 = "pacs.009.001.10";

    public CbdcRtgsLiquidityRail {
        if (platformCode == null
                || !PLATFORM_CBUAE_MONTRAN.equals(platformCode.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new IllegalArgumentException("platformCode must be CBUAE-MONTRAN-RTGS");
        }
        if (maxSingleOperationMinor == null || maxSingleOperationMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new IllegalArgumentException("maxSingleOperationMinor must be strictly positive");
        }
        platformCode = PLATFORM_CBUAE_MONTRAN;
        centralBankCode = CENTRAL_BANK_CBUAE;
        currency = CURRENCY_AED;
        iso20022MessageType = ISO_PACS_009;
        onboardedLfiBics = onboardedLfiBics == null ? Set.of() : Set.copyOf(onboardedLfiBics);
    }

    public static CbdcRtgsLiquidityRail cbuaeMontran(BigInteger maxSingleOperationMinor) {
        return cbuaeMontran(
                maxSingleOperationMinor,
                Set.of("NBADAEAAXXX", "EBILAEADXXX", "ADCBAAEAXXX", "LFI-FAB", "LFI-ENBD")
        );
    }

    public static CbdcRtgsLiquidityRail cbuaeMontran(
            BigInteger maxSingleOperationMinor,
            Set<String> onboardedLfiBics
    ) {
        return new CbdcRtgsLiquidityRail(
                PLATFORM_CBUAE_MONTRAN,
                CENTRAL_BANK_CBUAE,
                CURRENCY_AED,
                ISO_PACS_009,
                maxSingleOperationMinor,
                onboardedLfiBics
        );
    }

    public void validatePlatformAndCurrency(String requestedPlatform, String requestedCurrency)
            throws CbdcRtgsBusinessException {
        if (requestedPlatform == null
                || !PLATFORM_CBUAE_MONTRAN.equals(requestedPlatform.trim().toUpperCase(Locale.ROOT).replace('_', '-'))) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "rtgs_platform_unsupported",
                    "Unsupported RTGS platform: " + requestedPlatform
            );
        }
        if (requestedCurrency == null || !CURRENCY_AED.equalsIgnoreCase(requestedCurrency.trim())) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "rtgs_currency_invalid",
                    "CBUAE Montran RTGS DD-01 rail supports AED only"
            );
        }
    }

    public void assertLfiOnboarded(String lfiBicCode) throws CbdcRtgsBusinessException {
        if (lfiBicCode == null || lfiBicCode.isBlank()
                || !onboardedLfiBics.contains(lfiBicCode.trim().toUpperCase(Locale.ROOT))) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "rtgs_lfi_not_onboarded",
                    "LFI BIC is not onboarded on the CBUAE Montran RTGS DD-01 rail: " + lfiBicCode
            );
        }
    }

    public void validateAmount(BigInteger amountMinor) throws CbdcRtgsBusinessException {
        if (amountMinor == null || amountMinor.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcRtgsBusinessException(
                    400,
                    "invalid_amount",
                    "amountMinor must be strictly positive"
            );
        }
        if (amountMinor.compareTo(maxSingleOperationMinor) > 0) {
            throw new CbdcRtgsBusinessException(
                    422,
                    "rtgs_amount_exceeds_rail_limit",
                    "Requested Montran RTGS amount exceeds configured single-operation limit"
            );
        }
    }
}
