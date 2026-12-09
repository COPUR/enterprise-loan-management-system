package com.amanahfi.cbdc.journeys.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "amanahfi.cbdc.journeys.security")
public class CbdcFapi2SecurityProperties {

    private Map<String, String> trustedPublicKeysSpki = new LinkedHashMap<>();
    private String expectedIssuer = "";
    private String expectedAudience = "";
    /** Keycloak client id whose resource_access roles count; defaults to the expected audience. */
    private String keycloakClientId = "";
    private long maxDpopIatSkewSeconds = 60L;
    private long jtiTtlSeconds = 300L;
    private int jtiCacheMaxEntries = 10_000;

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
}
