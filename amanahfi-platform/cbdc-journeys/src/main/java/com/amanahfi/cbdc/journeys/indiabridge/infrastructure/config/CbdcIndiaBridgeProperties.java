package com.amanahfi.cbdc.journeys.indiabridge.infrastructure.config;

import com.amanahfi.cbdc.journeys.indiabridge.domain.model.CbdcIndiaBridgePocStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single validated Twelve-Factor configuration loader for ELMS-64:
 * Bilateral CBDC bridge proof of concept with India (UAE Digital Dirham <-> RBI Digital Rupee),
 * including feature kill switch, staged rollout percentage, mTLS live-transport guard, and I/O budgets.
 */
@Validated
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.india-bridge")
public class CbdcIndiaBridgeProperties {

    private boolean enabled = false;
    private boolean dryRun = true;

    @NotNull
    private CbdcIndiaBridgePocStatus pocStatus = CbdcIndiaBridgePocStatus.ANNOUNCED_POC_SPEC_PENDING;

    @Positive
    private long fxRateBps = 228_500L; // 1 AED = 22.85 INR (228,500 bps)

    @Positive
    private long quoteTtlSeconds = 120L;

    @Positive
    private long hitlAmountThresholdMinor = 1_000_000L; // 10,000.00 AED in fils

    private String corridorBaseUrl = "";
    private boolean mtlsEnabled = false;

    @Positive
    private int connectTimeoutMs = 2_000;

    @Positive
    private int readTimeoutMs = 5_000;

    @Min(0)
    @Max(100)
    private int rolloutPercent = 100;

    @Positive
    private int maxQueriesPerSettle = 16;

    @Positive
    private long maxLatencyMs = 2_000L;

    private List<String> onboardedIndiaBanks = new ArrayList<>(
            List.of("IN-SBI-01", "IN-HDFC-01", "IN-ICICI-01")
    );
    private List<String> sanctionedParticipants = new ArrayList<>();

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

    public CbdcIndiaBridgePocStatus getPocStatus() {
        return pocStatus;
    }

    public void setPocStatus(CbdcIndiaBridgePocStatus pocStatus) {
        this.pocStatus = pocStatus == null
                ? CbdcIndiaBridgePocStatus.ANNOUNCED_POC_SPEC_PENDING
                : pocStatus;
    }

    public long getFxRateBps() {
        return fxRateBps;
    }

    public void setFxRateBps(long fxRateBps) {
        this.fxRateBps = fxRateBps;
    }

    public long getQuoteTtlSeconds() {
        return quoteTtlSeconds;
    }

    public void setQuoteTtlSeconds(long quoteTtlSeconds) {
        this.quoteTtlSeconds = quoteTtlSeconds;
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

    public boolean isMtlsEnabled() {
        return mtlsEnabled;
    }

    public void setMtlsEnabled(boolean mtlsEnabled) {
        this.mtlsEnabled = mtlsEnabled;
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

    public int getRolloutPercent() {
        return rolloutPercent;
    }

    public void setRolloutPercent(int rolloutPercent) {
        this.rolloutPercent = rolloutPercent;
    }

    public int getMaxQueriesPerSettle() {
        return maxQueriesPerSettle;
    }

    public void setMaxQueriesPerSettle(int maxQueriesPerSettle) {
        this.maxQueriesPerSettle = maxQueriesPerSettle;
    }

    public long getMaxLatencyMs() {
        return maxLatencyMs;
    }

    public void setMaxLatencyMs(long maxLatencyMs) {
        this.maxLatencyMs = maxLatencyMs;
    }

    public List<String> getOnboardedIndiaBanks() {
        return onboardedIndiaBanks;
    }

    public void setOnboardedIndiaBanks(List<String> onboardedIndiaBanks) {
        this.onboardedIndiaBanks = onboardedIndiaBanks == null
                ? new ArrayList<>()
                : new ArrayList<>(onboardedIndiaBanks);
    }

    public Set<String> normalizedOnboardedBanks() {
        Set<String> normalized = new LinkedHashSet<>();
        for (String code : onboardedIndiaBanks) {
            if (code != null && !code.isBlank()) {
                normalized.add(code.trim().toUpperCase(Locale.ROOT));
            }
        }
        return Set.copyOf(normalized);
    }

    public List<String> getSanctionedParticipants() {
        return sanctionedParticipants;
    }

    public void setSanctionedParticipants(List<String> sanctionedParticipants) {
        this.sanctionedParticipants = sanctionedParticipants == null
                ? new ArrayList<>()
                : new ArrayList<>(sanctionedParticipants);
    }

    @AssertTrue(message = "Live UAE-India CBDC bridge mode (dry-run=false) requires HTTPS corridorBaseUrl and mtlsEnabled=true")
    public boolean isLiveTransportConfigValid() {
        return dryRun || hasValidLiveTransportConfig();
    }

    public boolean hasValidLiveTransportConfig() {
        return !corridorBaseUrl.isBlank()
                && corridorBaseUrl.startsWith("https://")
                && mtlsEnabled;
    }
}
