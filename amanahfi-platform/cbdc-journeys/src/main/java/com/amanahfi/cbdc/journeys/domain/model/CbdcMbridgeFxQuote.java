package com.amanahfi.cbdc.journeys.domain.model;

import java.math.BigInteger;
import java.time.Instant;
import java.util.Map;

/**
 * Time-bounded mBridge cross-border FX quote enforcing supported CBUAE corridors (AED <-> HKD/CNY/THB/SAR)
 * and atomic single-use PvP settlement (CB-09).
 */
public class CbdcMbridgeFxQuote {

    public enum Status {
        OPEN,
        SETTLED
    }

    private static final Map<String, String> CORRIDOR_TARGET_CURRENCY = Map.of(
            "UAE-HK", "HKD",
            "UAE-CN", "CNY",
            "UAE-TH", "THB",
            "UAE-SA", "SAR"
    );

    private final String quoteId;
    private final String walletId;
    private final String corridor;
    private final String sourceCurrency;
    private final String targetCurrency;
    private final BigInteger sourceAmountMinor;
    private final long fxRateBps;
    private final BigInteger targetAmountMinor;
    private Status status;
    private final Instant createdAt;
    private final Instant expiresAt;
    private Instant settledAt;
    private final Long version;

    public CbdcMbridgeFxQuote(
            String quoteId,
            String walletId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            BigInteger targetAmountMinor,
            Status status,
            Instant createdAt,
            Instant expiresAt,
            Instant settledAt,
            Long version
    ) {
        this.quoteId = quoteId;
        this.walletId = walletId;
        this.corridor = corridor;
        this.sourceCurrency = sourceCurrency;
        this.targetCurrency = targetCurrency;
        this.sourceAmountMinor = sourceAmountMinor;
        this.fxRateBps = fxRateBps;
        this.targetAmountMinor = targetAmountMinor;
        this.status = status;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.settledAt = settledAt;
        this.version = version;
    }

    public static CbdcMbridgeFxQuote issue(
            String quoteId,
            String walletId,
            String corridor,
            String sourceCurrency,
            String targetCurrency,
            BigInteger sourceAmountMinor,
            long fxRateBps,
            Instant createdAt,
            Instant expiresAt
    ) {
        if (quoteId == null || quoteId.isBlank() || quoteId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "quoteId is required (max 128 chars)");
        }
        if (walletId == null || walletId.isBlank() || walletId.trim().length() > 128) {
            throw new CbdcJourneyException(400, "invalid_request", "walletId is required (max 128 chars)");
        }
        if (corridor == null || sourceCurrency == null || targetCurrency == null) {
            throw new CbdcJourneyException(400, "invalid_request", "corridor, sourceCurrency, and targetCurrency are required");
        }
        String normCorridor = corridor.trim().toUpperCase();
        String normSrc = sourceCurrency.trim().toUpperCase();
        String normTgt = targetCurrency.trim().toUpperCase();
        String expectedTgt = CORRIDOR_TARGET_CURRENCY.get(normCorridor);
        if (!"AED".equals(normSrc) || expectedTgt == null || !expectedTgt.equals(normTgt)) {
            throw new CbdcJourneyDeniedException(422, "unsupported_mbridge_corridor",
                    "Unsupported mBridge corridor/pair: " + normCorridor + " (" + normSrc + "->" + normTgt + ")");
        }
        if (sourceAmountMinor == null || sourceAmountMinor.compareTo(BigInteger.ZERO) <= 0 || fxRateBps <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "sourceAmountMinor and fxRateBps must be positive");
        }
        if (createdAt == null || expiresAt == null || !expiresAt.isAfter(createdAt)) {
            throw new CbdcJourneyException(400, "invalid_request", "expiresAt must be after createdAt");
        }
        BigInteger targetAmount = sourceAmountMinor
                .multiply(BigInteger.valueOf(fxRateBps))
                .divide(BigInteger.valueOf(10_000L));
        if (targetAmount.compareTo(BigInteger.ZERO) <= 0) {
            throw new CbdcJourneyException(400, "invalid_amount", "Converted targetAmountMinor must be positive");
        }
        return new CbdcMbridgeFxQuote(
                quoteId.trim(),
                walletId.trim(),
                normCorridor,
                normSrc,
                normTgt,
                sourceAmountMinor,
                fxRateBps,
                targetAmount,
                Status.OPEN,
                createdAt,
                expiresAt,
                null,
                null
        );
    }

    public void assertSettleable(Instant now) {
        if (status != Status.OPEN) {
            throw new CbdcJourneyException(409, "fx_quote_already_settled",
                    "mBridge FX quote already settled: " + quoteId);
        }
        if (now == null || !now.isBefore(expiresAt)) {
            throw new CbdcJourneyDeniedException(422, "fx_quote_expired",
                    "mBridge FX quote expired at " + expiresAt + ": " + quoteId);
        }
    }

    public void markSettled(Instant now) {
        assertSettleable(now);
        this.status = Status.SETTLED;
        this.settledAt = now;
    }

    public String getQuoteId() { return quoteId; }
    public String getWalletId() { return walletId; }
    public String getCorridor() { return corridor; }
    public String getSourceCurrency() { return sourceCurrency; }
    public String getTargetCurrency() { return targetCurrency; }
    public BigInteger getSourceAmountMinor() { return sourceAmountMinor; }
    public long getFxRateBps() { return fxRateBps; }
    public BigInteger getTargetAmountMinor() { return targetAmountMinor; }
    public Status getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getSettledAt() { return settledAt; }
    public Long getVersion() { return version; }
}
