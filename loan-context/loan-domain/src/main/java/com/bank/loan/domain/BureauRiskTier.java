package com.bank.loan.domain;

/**
 * Credit bureau risk tier mapped across KKB/Findeks score bounds (1..1900).
 */
public enum BureauRiskTier {
    EXCELLENT(1500, 1900),
    GOOD(1100, 1499),
    FAIR(800, 1099),
    POOR(1, 799);

    public static final int MIN_SCORE = 1;
    public static final int MAX_SCORE = 1900;

    private final int minScore;
    private final int maxScore;

    BureauRiskTier(int minScore, int maxScore) {
        this.minScore = minScore;
        this.maxScore = maxScore;
    }

    public static BureauRiskTier fromScore(int score) {
        if (score < MIN_SCORE || score > MAX_SCORE) {
            throw new IllegalArgumentException(
                "Bureau score must be between " + MIN_SCORE + " and " + MAX_SCORE + ": " + score);
        }
        for (BureauRiskTier tier : values()) {
            if (score >= tier.minScore && score <= tier.maxScore) {
                return tier;
            }
        }
        throw new IllegalStateException("Unmapped bureau score: " + score);
    }
}
