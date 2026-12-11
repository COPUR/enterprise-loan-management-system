package com.amanahfi.cbdc.journeys.infrastructure.security.iam;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Keycloak IAM settings (ADR-019): the application-side half of the single config loader. Values are bound from the
 * environment variables defined in {@code iam/keycloak/iam-config.sh}; defaults here are pinned to that loader by
 * CbdcIamConfigLoaderTest, and {@link #validationErrors} fails startup on anything missing or out of policy.
 */
@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.iam")
public class CbdcIamProperties {

    private boolean enabled = false;
    private String issuerUri = "";
    private String jwkSetUri = "";
    private String resourceClientId = "cbdc-wallet-api";
    private long stepUpThresholdMinor = 100_000L;
    /** ADR-019 Accepted: per wallet tier (TIER_1..TIER_3); a missing tier uses {@link #stepUpThresholdMinor}. */
    private Map<String, Long> stepUpThresholdByTier = new LinkedHashMap<>();
    private List<String> stepUpAcrValues = new ArrayList<>(List.of("loa2", "loa3"));
    private List<String> allowedAlgorithms = new ArrayList<>(List.of("PS256", "ES256"));

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getIssuerUri() { return issuerUri; }
    public void setIssuerUri(String issuerUri) { this.issuerUri = issuerUri == null ? "" : issuerUri.trim(); }
    public String getJwkSetUri() { return jwkSetUri; }
    public void setJwkSetUri(String jwkSetUri) { this.jwkSetUri = jwkSetUri == null ? "" : jwkSetUri.trim(); }
    public String getResourceClientId() { return resourceClientId; }
    public void setResourceClientId(String resourceClientId) { this.resourceClientId = resourceClientId; }
    public long getStepUpThresholdMinor() { return stepUpThresholdMinor; }
    public void setStepUpThresholdMinor(long stepUpThresholdMinor) { this.stepUpThresholdMinor = stepUpThresholdMinor; }
    public Map<String, Long> getStepUpThresholdByTier() { return stepUpThresholdByTier; }
    public void setStepUpThresholdByTier(Map<String, Long> byTier) {
        this.stepUpThresholdByTier = new LinkedHashMap<>();
        if (byTier != null) {
            byTier.forEach((k, v) -> this.stepUpThresholdByTier.put(k.trim().toUpperCase(Locale.ROOT), v));
        }
    }

    /** Step-up threshold (minor units) for a wallet tier, falling back to the default threshold. */
    public long stepUpThresholdFor(String tier) {
        if (tier == null) {
            return stepUpThresholdMinor;
        }
        Long t = stepUpThresholdByTier.get(tier.trim().toUpperCase(Locale.ROOT));
        return t == null ? stepUpThresholdMinor : t;
    }

    public List<String> getStepUpAcrValues() { return stepUpAcrValues; }
    public void setStepUpAcrValues(List<String> stepUpAcrValues) { this.stepUpAcrValues = new ArrayList<>(stepUpAcrValues); }
    public List<String> getAllowedAlgorithms() { return allowedAlgorithms; }
    public void setAllowedAlgorithms(List<String> allowedAlgorithms) { this.allowedAlgorithms = new ArrayList<>(allowedAlgorithms); }

    /** Explicit JWKS URI, else the Keycloak realm default {@code <issuer>/protocol/openid-connect/certs}. */
    public String effectiveJwkSetUri() {
        if (!jwkSetUri.isBlank()) {
            return jwkSetUri;
        }
        if (issuerUri.isBlank()) {
            return "";
        }
        return issuerUri.replaceAll("/+$", "") + "/protocol/openid-connect/certs";
    }

    private static final Set<String> FAPI_ALGORITHMS = Set.of("PS256", "ES256", "PS384", "ES384", "PS512", "ES512");

    /** Every configuration problem, each naming the environment variable to fix. Empty means valid. */
    public List<String> validationErrors(String expectedIssuer, String expectedAudience) {
        return validationErrors(expectedIssuer, expectedAudience, null);
    }

    /** @param roleClientId the client whose {@code resource_access} roles the #160 role mapper reads (null skips the check) */
    public List<String> validationErrors(String expectedIssuer, String expectedAudience, String roleClientId) {
        List<String> errors = new ArrayList<>();
        if (roleClientId != null && resourceClientId != null && !resourceClientId.isBlank()
                && !roleClientId.equals(resourceClientId)) {
            errors.add("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID must equal CBDC_IAM_API_CLIENT_ID (one role source)");
        }
        if (expectedIssuer == null || expectedIssuer.isBlank() || effectiveJwkSetUri().isBlank()) {
            errors.add("issuer is required: set CBDC_JOURNEYS_JWT_ISSUER and CBDC_IAM_ISSUER_URI (or CBDC_IAM_JWK_SET_URI)");
        } else if (!issuerUri.isBlank() && !issuerUri.replaceAll("/+$", "").equals(expectedIssuer.replaceAll("/+$", ""))) {
            errors.add("CBDC_IAM_ISSUER_URI must equal CBDC_JOURNEYS_JWT_ISSUER");
        }
        if (expectedAudience == null || expectedAudience.isBlank()) {
            errors.add("audience is required: set CBDC_JOURNEYS_JWT_AUDIENCE");
        }
        if (resourceClientId == null || resourceClientId.isBlank()) {
            errors.add("CBDC_IAM_API_CLIENT_ID must not be blank");
        }
        stepUpThresholdByTier.forEach((tier, v) -> {
            if (v == null || v < 0) {
                errors.add("CBDC_IAM_STEP_UP_THRESHOLD_" + tier + "_MINOR must be >= 0");
            }
        });
        if (stepUpThresholdMinor < 0) {
            errors.add("CBDC_IAM_STEP_UP_THRESHOLD_MINOR must be >= 0");
        }
        if (stepUpAcrValues == null || stepUpAcrValues.isEmpty()) {
            errors.add("CBDC_IAM_STEP_UP_ACR_VALUES must list at least one MFA level (loa2, loa3)");
        } else if (stepUpAcrValues.contains("loa1")) {
            errors.add("CBDC_IAM_STEP_UP_ACR_VALUES must not accept loa1 (no MFA)");
        }
        if (allowedAlgorithms == null || allowedAlgorithms.isEmpty() || !FAPI_ALGORITHMS.containsAll(allowedAlgorithms)) {
            errors.add("CBDC_IAM_ALLOWED_ALGORITHMS must list FAPI algorithms only " + FAPI_ALGORITHMS.stream().sorted().toList());
        }
        return errors;
    }
}
