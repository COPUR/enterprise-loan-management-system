package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Twelve-Factor configuration for CB-17 CBUAE supervisory observer limits monitoring.
 */
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.supervisory")
public class CbdcSupervisoryProperties {

    private int nearLimitRatioBps = 8000;

    public int getNearLimitRatioBps() {
        return nearLimitRatioBps;
    }

    public void setNearLimitRatioBps(int nearLimitRatioBps) {
        if (nearLimitRatioBps <= 0 || nearLimitRatioBps > 10_000) {
            throw new IllegalArgumentException(
                    "amanahfi.cbdc.journeys.supervisory.near-limit-ratio-bps must be between 1 and 10000");
        }
        this.nearLimitRatioBps = nearLimitRatioBps;
    }
}
