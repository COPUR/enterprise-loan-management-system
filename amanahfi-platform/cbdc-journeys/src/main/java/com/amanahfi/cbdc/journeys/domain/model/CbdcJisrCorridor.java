package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;

/**
 * Bilateral Jisr cross-border corridors in scope for DD-17 (ELMS-61).
 */
public enum CbdcJisrCorridor {
    UAE_CN("UAE-CN", "AED", "CNY", 27_220L),
    UAE_AZ("UAE-AZ", "AED", "AZN", 4_628L);

    private final String wireCode;
    private final String sourceCurrency;
    private final String targetCurrency;
    private final long fxRateBps;

    CbdcJisrCorridor(String wireCode, String sourceCurrency, String targetCurrency, long fxRateBps) {
        this.wireCode = wireCode;
        this.sourceCurrency = sourceCurrency;
        this.targetCurrency = targetCurrency;
        this.fxRateBps = fxRateBps;
    }

    public String wireCode() {
        return wireCode;
    }

    public String sourceCurrency() {
        return sourceCurrency;
    }

    public String targetCurrency() {
        return targetCurrency;
    }

    public long fxRateBps() {
        return fxRateBps;
    }

    public BigInteger convertToTargetMinor(BigInteger sourceAmountMinor) {
        return sourceAmountMinor
                .multiply(BigInteger.valueOf(fxRateBps))
                .divide(BigInteger.valueOf(10_000L));
    }

    public static CbdcJisrCorridor fromWireCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CbdcJourneyDeniedException(422, "jisr_corridor_unsupported", "corridorId is required");
        }
        String normalized = raw.trim().toUpperCase().replace('_', '-');
        for (CbdcJisrCorridor corridor : values()) {
            if (corridor.wireCode.equals(normalized)) {
                return corridor;
            }
        }
        throw new CbdcJourneyDeniedException(422, "jisr_corridor_unsupported",
                "Unsupported Jisr bilateral corridor: " + raw);
    }
}
