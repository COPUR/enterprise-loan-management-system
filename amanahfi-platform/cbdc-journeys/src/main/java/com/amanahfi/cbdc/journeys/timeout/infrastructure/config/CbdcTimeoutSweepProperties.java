package com.amanahfi.cbdc.journeys.timeout.infrastructure.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Single validated Twelve-Factor configuration loader for ELMS-143:
 * CBDC settlement timeout sweep-back and reconciliation.
 */
@Validated
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.timeout-sweep")
public class CbdcTimeoutSweepProperties {

    private boolean enabled = false;

    @Positive
    private long defaultTimeoutSeconds = 300L;

    @Positive
    private long maxTimeoutSeconds = 86_400L;

    @Min(1)
    @Max(100)
    private int maxBatchSize = 50;

    @Min(0)
    @Max(100)
    private int rolloutPercent = 100;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getDefaultTimeoutSeconds() {
        return defaultTimeoutSeconds;
    }

    public void setDefaultTimeoutSeconds(long defaultTimeoutSeconds) {
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
    }

    public long getMaxTimeoutSeconds() {
        return maxTimeoutSeconds;
    }

    public void setMaxTimeoutSeconds(long maxTimeoutSeconds) {
        this.maxTimeoutSeconds = maxTimeoutSeconds;
    }

    public int getMaxBatchSize() {
        return maxBatchSize;
    }

    public void setMaxBatchSize(int maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
    }

    public int getRolloutPercent() {
        return rolloutPercent;
    }

    public void setRolloutPercent(int rolloutPercent) {
        this.rolloutPercent = rolloutPercent;
    }

    @AssertTrue(message = "defaultTimeoutSeconds must be less than or equal to maxTimeoutSeconds")
    public boolean isTimeoutBoundsValid() {
        return defaultTimeoutSeconds > 0
                && maxTimeoutSeconds > 0
                && defaultTimeoutSeconds <= maxTimeoutSeconds;
    }
}
