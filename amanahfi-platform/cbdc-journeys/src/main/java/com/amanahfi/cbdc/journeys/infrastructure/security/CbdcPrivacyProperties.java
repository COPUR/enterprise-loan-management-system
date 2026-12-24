package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigInteger;

/**
 * Twelve-Factor configuration for CB-14 controlled anonymity vs. regulator traceability threshold.
 */
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.privacy")
public class CbdcPrivacyProperties {

    private BigInteger smallValueThresholdMinor = BigInteger.valueOf(10_000L);

    public BigInteger getSmallValueThresholdMinor() {
        return smallValueThresholdMinor;
    }

    public void setSmallValueThresholdMinor(BigInteger smallValueThresholdMinor) {
        if (smallValueThresholdMinor == null || smallValueThresholdMinor.compareTo(BigInteger.ZERO) < 0) {
            throw new IllegalArgumentException("amanahfi.cbdc.journeys.privacy.small-value-threshold-minor must be >= 0");
        }
        this.smallValueThresholdMinor = smallValueThresholdMinor;
    }
}
