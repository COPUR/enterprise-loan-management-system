package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.security")
public class CbdcFapi2SecurityProperties {

    private static final Pattern CLIENT_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,255}$");

    private Map<String, String> trustedPublicKeysSpki = new LinkedHashMap<>();
    private String expectedIssuer = "";
    private String expectedAudience = "";
    /** Keycloak client id whose resource_access roles count; defaults to the expected audience. */
    private String keycloakClientId = "";
    private long maxDpopIatSkewSeconds = 60L;
    private long jtiTtlSeconds = 300L;
    private int jtiCacheMaxEntries = 10_000;
    /** Refuse to start when required settings are missing (CBDC_JOURNEYS_SECURITY_FAIL_FAST, default true). */
    private boolean failFastOnMissingConfig = true;

    public Map<String, String> getTrustedPublicKeysSpki() {
        return trustedPublicKeysSpki;
    }

    public void setTrustedPublicKeysSpki(Map<String, String> trustedPublicKeysSpki) {
        this.trustedPublicKeysSpki = trustedPublicKeysSpki == null ? new LinkedHashMap<>() : new LinkedHashMap<>(trustedPublicKeysSpki);
    }

    public String getExpectedIssuer() {
        return expectedIssuer;
    }

    public void setExpectedIssuer(String expectedIssuer) {
        this.expectedIssuer = expectedIssuer == null ? "" : expectedIssuer;
    }

    public String getExpectedAudience() {
        return expectedAudience;
    }

    public void setExpectedAudience(String expectedAudience) {
        this.expectedAudience = expectedAudience == null ? "" : expectedAudience;
    }

    public long getMaxDpopIatSkewSeconds() {
        return maxDpopIatSkewSeconds;
    }

    public void setMaxDpopIatSkewSeconds(long maxDpopIatSkewSeconds) {
        this.maxDpopIatSkewSeconds = maxDpopIatSkewSeconds;
    }

    public long getJtiTtlSeconds() {
        return jtiTtlSeconds;
    }

    public void setJtiTtlSeconds(long jtiTtlSeconds) {
        this.jtiTtlSeconds = jtiTtlSeconds;
    }

    public int getJtiCacheMaxEntries() {
        return jtiCacheMaxEntries;
    }

    public void setJtiCacheMaxEntries(int jtiCacheMaxEntries) {
        this.jtiCacheMaxEntries = jtiCacheMaxEntries;
    }

    public String getKeycloakClientId() {
        return keycloakClientId;
    }

    public void setKeycloakClientId(String keycloakClientId) {
        this.keycloakClientId = keycloakClientId;
    }

    public String effectiveKeycloakClientId() {
        return (keycloakClientId == null || keycloakClientId.isBlank()) ? expectedAudience : keycloakClientId;
    }

    public boolean isFailFastOnMissingConfig() {
        return failFastOnMissingConfig;
    }

    public void setFailFastOnMissingConfig(boolean failFastOnMissingConfig) {
        this.failFastOnMissingConfig = failFastOnMissingConfig;
    }

    /** Validates every security setting; problems name the environment variable that sets them. */
    public void validateRequired() {
        validateRequired(false);
    }

    /**
     * @param keysFromKeycloakJwks true when ADR-019 Keycloak IAM is on: signing keys come from the realm JWKS,
     *                             so static SPKI keys are not required.
     */
    public void validateRequired(boolean keysFromKeycloakJwks) {
        List<String> problems = new ArrayList<>();
        if (isBlank(expectedIssuer)) {
            problems.add("CBDC_JOURNEYS_JWT_ISSUER is required (expected-issuer)");
        }
        if (isBlank(expectedAudience)) {
            problems.add("CBDC_JOURNEYS_JWT_AUDIENCE is required (expected-audience)");
        }
        if (!keysFromKeycloakJwks && (trustedPublicKeysSpki.isEmpty() || trustedPublicKeysSpki.values().stream().anyMatch(CbdcFapi2SecurityProperties::isBlank))) {
            problems.add("CBDC_JWT_PUBLIC_KEY_SPKI is required (trusted-public-keys-spki.<kid>)");
        }
        if (!isBlank(keycloakClientId) && !CLIENT_ID.matcher(keycloakClientId).matches()) {
            problems.add("CBDC_JOURNEYS_KEYCLOAK_CLIENT_ID must match " + CLIENT_ID.pattern());
        }
        if (maxDpopIatSkewSeconds < 0) {
            problems.add("max-dpop-iat-skew-seconds must be >= 0");
        }
        if (jtiTtlSeconds <= 0) {
            problems.add("jti-ttl-seconds must be > 0");
        }
        if (jtiCacheMaxEntries <= 0) {
            problems.add("jti-cache-max-entries must be > 0");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Invalid CBDC journeys security configuration: " + String.join("; ", problems));
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
