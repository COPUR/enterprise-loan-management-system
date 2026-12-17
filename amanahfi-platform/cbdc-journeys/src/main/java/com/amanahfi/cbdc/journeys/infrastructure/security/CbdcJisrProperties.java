package com.amanahfi.cbdc.journeys.infrastructure.security;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

/**
 * Single validated Twelve-Factor configuration loader for the DD-17 Jisr bilateral CBDC adapter.
 */
@Validated
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.jisr")
public class CbdcJisrProperties {

    private boolean enabled = false;
    private boolean dryRun = true;

    @Positive
    private long hitlAmountThresholdMinor = 1_000_000L;

    private String corridorBaseUrl = "";

    @Positive
    private int connectTimeoutMs = 2_000;

    @Positive
    private int readTimeoutMs = 5_000;

    private boolean mtlsEnabled = false;
    private List<String> sanctionedParticipants = new ArrayList<>();

    @Min(0)
    @Max(100)
    private int rolloutPercent = 100;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public void setDryRun(boolean dryRun) {
        this.dryRun = dryRun;
    }

    public long getHitlAmountThresholdMinor() {
        return hitlAmountThresholdMinor;
    }

    public void setHitlAmountThresholdMinor(long hitlAmountThresholdMinor) {
        this.hitlAmountThresholdMinor = hitlAmountThresholdMinor;
    }

    public String getCorridorBaseUrl() {
        return corridorBaseUrl;
    }

    public void setCorridorBaseUrl(String corridorBaseUrl) {
        this.corridorBaseUrl = corridorBaseUrl == null ? "" : corridorBaseUrl.trim();
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public boolean isMtlsEnabled() {
        return mtlsEnabled;
    }

    public void setMtlsEnabled(boolean mtlsEnabled) {
        this.mtlsEnabled = mtlsEnabled;
    }

    public List<String> getSanctionedParticipants() {
        return sanctionedParticipants;
    }

    public void setSanctionedParticipants(List<String> sanctionedParticipants) {
        this.sanctionedParticipants = sanctionedParticipants == null ? new ArrayList<>() : new ArrayList<>(sanctionedParticipants);
    }

    public int getRolloutPercent() {
        return rolloutPercent;
    }

    public void setRolloutPercent(int rolloutPercent) {
        this.rolloutPercent = rolloutPercent;
    }

    @AssertTrue(message = "Live Jisr corridor mode (dry-run=false) requires HTTPS corridorBaseUrl and mtlsEnabled=true")
    public boolean isLiveCorridorConfigValid() {
        return dryRun || hasValidLiveCorridorConfig();
    }

    public boolean hasValidLiveCorridorConfig() {
        return !corridorBaseUrl.isBlank()
                && corridorBaseUrl.startsWith("https://")
                && mtlsEnabled;
    }
}
