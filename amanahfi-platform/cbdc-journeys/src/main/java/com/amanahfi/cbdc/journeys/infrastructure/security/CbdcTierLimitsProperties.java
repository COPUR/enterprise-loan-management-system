package com.amanahfi.cbdc.journeys.infrastructure.security;

import com.amanahfi.cbdc.journeys.domain.model.CbdcWalletTier;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigInteger;
import java.util.EnumMap;
import java.util.Map;

/**
 * Twelve-Factor configuration for CBDC wallet KYC tier limits.
 * CBUAE has not published final numeric limits; defaults are placeholder test values
 * documented in ADR-018 and overridden via CBDC_JOURNEYS_TIER_* environment variables.
 */
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.tier-limits")
public class CbdcTierLimitsProperties {

    private Map<CbdcWalletTier, TierLimit> tiers = defaultTiers();

    public Map<CbdcWalletTier, TierLimit> getTiers() {
        return tiers;
    }

    public void setTiers(Map<CbdcWalletTier, TierLimit> tiers) {
        Map<CbdcWalletTier, TierLimit> merged = defaultTiers();
        if (tiers != null) {
            tiers.forEach((tier, configured) -> {
                if (tier != null && configured != null) {
                    merged.put(tier, configured);
                }
            });
        }
        this.tiers = merged;
    }

    public TierLimit limitFor(CbdcWalletTier tier) {
        TierLimit configured = tiers.get(tier);
        if (configured != null) {
            return configured;
        }
        return TierLimit.fromEnum(tier);
    }

    public static Map<CbdcWalletTier, TierLimit> defaultTiers() {
        Map<CbdcWalletTier, TierLimit> defaults = new EnumMap<>(CbdcWalletTier.class);
        for (CbdcWalletTier tier : CbdcWalletTier.values()) {
            defaults.put(tier, TierLimit.fromEnum(tier));
        }
        return defaults;
    }

    public static class TierLimit {
        private BigInteger maxHoldingMinor = CbdcWalletTier.TIER_1.maxHoldingMinor();
        private BigInteger perTxCapMinor = CbdcWalletTier.TIER_1.perTxCapMinor();
        private BigInteger dailyCapMinor = CbdcWalletTier.TIER_1.dailyCapMinor();
        private BigInteger offlineCapMinor = CbdcWalletTier.TIER_1.offlineCapMinor();

        public TierLimit() {
        }

        public TierLimit(
                BigInteger maxHoldingMinor,
                BigInteger perTxCapMinor,
                BigInteger dailyCapMinor,
                BigInteger offlineCapMinor
        ) {
            this.maxHoldingMinor = maxHoldingMinor;
            this.perTxCapMinor = perTxCapMinor;
            this.dailyCapMinor = dailyCapMinor;
            this.offlineCapMinor = offlineCapMinor;
        }

        public static TierLimit fromEnum(CbdcWalletTier tier) {
            return new TierLimit(
                    tier.maxHoldingMinor(),
                    tier.perTxCapMinor(),
                    tier.dailyCapMinor(),
                    tier.offlineCapMinor()
            );
        }

        public BigInteger getMaxHoldingMinor() { return maxHoldingMinor; }
        public void setMaxHoldingMinor(BigInteger maxHoldingMinor) {
            if (maxHoldingMinor != null && maxHoldingMinor.compareTo(BigInteger.ZERO) > 0) {
                this.maxHoldingMinor = maxHoldingMinor;
            }
        }

        public BigInteger getPerTxCapMinor() { return perTxCapMinor; }
        public void setPerTxCapMinor(BigInteger perTxCapMinor) {
            if (perTxCapMinor != null && perTxCapMinor.compareTo(BigInteger.ZERO) > 0) {
                this.perTxCapMinor = perTxCapMinor;
            }
        }

        public BigInteger getDailyCapMinor() { return dailyCapMinor; }
        public void setDailyCapMinor(BigInteger dailyCapMinor) {
            if (dailyCapMinor != null && dailyCapMinor.compareTo(BigInteger.ZERO) > 0) {
                this.dailyCapMinor = dailyCapMinor;
            }
        }

        public BigInteger getOfflineCapMinor() { return offlineCapMinor; }
        public void setOfflineCapMinor(BigInteger offlineCapMinor) {
            if (offlineCapMinor != null && offlineCapMinor.compareTo(BigInteger.ZERO) > 0) {
                this.offlineCapMinor = offlineCapMinor;
            }
        }
    }
}
