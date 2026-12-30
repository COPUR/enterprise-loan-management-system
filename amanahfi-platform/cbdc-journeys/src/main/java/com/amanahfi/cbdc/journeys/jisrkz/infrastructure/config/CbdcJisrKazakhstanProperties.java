package com.amanahfi.cbdc.journeys.jisrkz.infrastructure.config;

import com.amanahfi.cbdc.journeys.jisrkz.domain.model.CbdcJisrLeadGovernanceStatus;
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
 * Single validated Twelve-Factor configuration loader for ELMS-101:
 * Jisr Kazakhstan corridor (NBK lead participant) multi-CBDC cross-border settlement & governance.
 */
@Validated
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.jisr-kz")
public class CbdcJisrKazakhstanProperties {

    private boolean enabled = false;
    private boolean dryRun = true;

    @NotNull
    private CbdcJisrLeadGovernanceStatus governanceStatus =
            CbdcJisrLeadGovernanceStatus.AGREEMENT_SIGNED_SPEC_PENDING;

    @Positive
    private long fxRateBps = 1_360_000L; // 1 AED = 136.00 KZT (1,360,000 bps)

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

    private List<String> onboardedKazakhstanBanks = new ArrayList<>(
            List.of("KZ-HALYK-01", "KZ-KASPI-01", "KZ-FORTE-01")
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

    public CbdcJisrLeadGovernanceStatus getGovernanceStatus() {
        return governanceStatus;
    }

    public void setGovernanceStatus(CbdcJisrLeadGovernanceStatus governanceStatus) {
        this.governanceStatus = governanceStatus == null
                ? CbdcJisrLeadGovernanceStatus.AGREEMENT_SIGNED_SPEC_PENDING
                : governanceStatus;
    }

    public long getFxRateBps() {
        return fxRateBps;
    }

    public void setFxRateBps(long fxRateBps) {
        this.fxRateBps = fxRateBps;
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

    public List<String> getOnboardedKazakhstanBanks() {
        return onboardedKazakhstanBanks;
    }

    public void setOnboardedKazakhstanBanks(List<String> onboardedKazakhstanBanks) {
        this.onboardedKazakhstanBanks = onboardedKazakhstanBanks == null
                ? new ArrayList<>()
                : new ArrayList<>(onboardedKazakhstanBanks);
    }

    public Set<String> normalizedOnboardedBanks() {
        Set<String> normalized = new LinkedHashSet<>();
        for (String code : onboardedKazakhstanBanks) {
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

    @AssertTrue(message = "Live Jisr Kazakhstan corridor mode (dry-run=false) requires HTTPS corridorBaseUrl and mtlsEnabled=true")
    public boolean isLiveTransportConfigValid() {
        return dryRun || hasValidLiveTransportConfig();
    }

    public boolean hasValidLiveTransportConfig() {
        return !corridorBaseUrl.isBlank()
                && corridorBaseUrl.startsWith("https://")
                && mtlsEnabled;
    }
}
