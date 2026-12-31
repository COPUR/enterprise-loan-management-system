package com.amanahfi.cbdc.journeys.rtgs.infrastructure.config;

import com.amanahfi.cbdc.journeys.rtgs.domain.model.CbdcRtgsReadinessStatus;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single validated Twelve-Factor configuration loader for ELMS-103:
 * CBUAE next-generation RTGS integration (Montran) high-value settlement & DD-01 CBDC mint/burn readiness.
 */
@Validated
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.montran-rtgs")
public class CbdcMontranRtgsProperties {

    private boolean enabled = false;
    private boolean dryRun = true;

    @NotNull
    private CbdcRtgsReadinessStatus readinessStatus =
            CbdcRtgsReadinessStatus.AGREEMENT_SIGNED_SPEC_PENDING;

    @Positive
    private long maxSingleOperationMinor = 50_000_000_000L; // 500,000,000.00 AED in fils

    @Positive
    private long dualControlThresholdMinor = 500_000_000L; // 5,000,000.00 AED in fils

    private String rtgsBaseUrl = "";
    private boolean mtlsEnabled = false;

    @Positive
    private int connectTimeoutMs = 2_000;

    @Positive
    private int readTimeoutMs = 5_000;

    @Min(0)
    @Max(100)
    private int rolloutPercent = 100;

    @Positive
    private int maxQueriesPerOperation = 16;

    @Positive
    private long maxLatencyMs = 2_000L;

    private List<String> onboardedLfiBics = new ArrayList<>(
            List.of("NBADAEAAXXX", "EBILAEADXXX", "ADCBAAEAXXX", "LFI-FAB", "LFI-ENBD")
    );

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

    public CbdcRtgsReadinessStatus getReadinessStatus() {
        return readinessStatus;
    }

    public void setReadinessStatus(CbdcRtgsReadinessStatus readinessStatus) {
        this.readinessStatus = readinessStatus == null
                ? CbdcRtgsReadinessStatus.AGREEMENT_SIGNED_SPEC_PENDING
                : readinessStatus;
    }

    public long getMaxSingleOperationMinor() {
        return maxSingleOperationMinor;
    }

    public BigInteger maxSingleOperationMinorAsBigInteger() {
        return BigInteger.valueOf(maxSingleOperationMinor);
    }

    public void setMaxSingleOperationMinor(long maxSingleOperationMinor) {
        this.maxSingleOperationMinor = maxSingleOperationMinor;
    }

    public long getDualControlThresholdMinor() {
        return dualControlThresholdMinor;
    }

    public void setDualControlThresholdMinor(long dualControlThresholdMinor) {
        this.dualControlThresholdMinor = dualControlThresholdMinor;
    }

    public String getRtgsBaseUrl() {
        return rtgsBaseUrl;
    }

    public void setRtgsBaseUrl(String rtgsBaseUrl) {
        this.rtgsBaseUrl = rtgsBaseUrl == null ? "" : rtgsBaseUrl.trim();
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

    public int getMaxQueriesPerOperation() {
        return maxQueriesPerOperation;
    }

    public void setMaxQueriesPerOperation(int maxQueriesPerOperation) {
        this.maxQueriesPerOperation = maxQueriesPerOperation;
    }

    public long getMaxLatencyMs() {
        return maxLatencyMs;
    }

    public void setMaxLatencyMs(long maxLatencyMs) {
        this.maxLatencyMs = maxLatencyMs;
    }

    public List<String> getOnboardedLfiBics() {
        return onboardedLfiBics;
    }

    public void setOnboardedLfiBics(List<String> onboardedLfiBics) {
        this.onboardedLfiBics = onboardedLfiBics == null
                ? new ArrayList<>()
                : new ArrayList<>(onboardedLfiBics);
    }

    public Set<String> normalizedOnboardedLfiBics() {
        Set<String> normalized = new LinkedHashSet<>();
        for (String bic : onboardedLfiBics) {
            if (bic != null && !bic.isBlank()) {
                normalized.add(bic.trim().toUpperCase(Locale.ROOT));
            }
        }
        return Set.copyOf(normalized);
    }

    @AssertTrue(message = "Live CBUAE Montran RTGS mode (dry-run=false) requires HTTPS rtgsBaseUrl and mtlsEnabled=true")
    public boolean isLiveTransportConfigValid() {
        return dryRun || hasValidLiveTransportConfig();
    }

    public boolean hasValidLiveTransportConfig() {
        return !rtgsBaseUrl.isBlank()
                && rtgsBaseUrl.startsWith("https://")
                && mtlsEnabled;
    }
}
