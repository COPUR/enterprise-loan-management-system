package com.amanahfi.cbdc.journeys.indiabridge.domain.model;

import com.amanahfi.cbdc.journeys.indiabridge.domain.exception.CbdcIndiaBridgeBusinessException;

import java.math.BigInteger;
import java.time.Instant;

/**
 * Immutable AED-to-INR FX quote value object for the UAE-India bilateral CBDC bridge proof of concept.
 */
public record CbdcIndiaBridgeFxQuote(
        String quoteId,
        String corridorId,
        String sourceCurrency,
        String targetCurrency,
        BigInteger sourceAmountMinor,
        long fxRateBps,
        BigInteger targetAmountMinor,
        Instant quotedAt,
        Instant expiresAt
) {
    public boolean isExpiredAt(Instant evaluationTime) {
        return evaluationTime.isAfter(expiresAt);
    }

    public void assertValidFor(BigInteger requestedAmountMinor, Instant evaluationTime)
            throws CbdcIndiaBridgeBusinessException {
        if (isExpiredAt(evaluationTime)) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_fx_quote_expired",
                    "UAE-India bilateral CBDC bridge FX quote has expired: " + quoteId
            );
        }
        if (requestedAmountMinor == null || sourceAmountMinor.compareTo(requestedAmountMinor) != 0) {
            throw new CbdcIndiaBridgeBusinessException(
                    422,
                    "india_bridge_fx_quote_amount_mismatch",
                    "Requested AED amount does not match quoted amount on quote: " + quoteId
            );
        }
    }
}
