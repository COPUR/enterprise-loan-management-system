package com.amanahfi.gateway.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * Externalized Twelve-Factor configuration for gateway DPoP verification (RFC 9449).
 */
@ConfigurationProperties(prefix = "gateway.dpop")
public class DPoPProperties {

    private boolean enabled = true;
    private Duration maxProofAge = Duration.ofSeconds(60);
    private Duration clockSkew = Duration.ofSeconds(60);
    private boolean requireNonce = false;
    private boolean requireCnfJkt = true;
    private String publicBaseUrl = "";
    private boolean trustForwardedHeaders = false;
    private List<String> trustedProxies = List.of();
    private String nonceSecret = "";
    private Duration nonceTtl = Duration.ofSeconds(300);
    private int maxReplayCacheSize = 10_000;
    private List<String> protectedPathPrefixes = List.of("/api/v1/");
    private List<String> excludedPathPrefixes = List.of(
            "/actuator/",
            "/oauth2/",
            "/.well-known/",
            "/swagger-ui/",
            "/v3/api-docs/",
            "/fallback/"
    );
    private Set<String> allowedAlgorithms = Set.of(
            "ES256", "ES384", "ES512",
            "RS256", "RS384", "RS512",
            "PS256", "PS384", "PS512"
    );

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getMaxProofAge() {
        return maxProofAge;
    }

    public void setMaxProofAge(Duration maxProofAge) {
        this.maxProofAge = maxProofAge;
    }

    public Duration getClockSkew() {
        return clockSkew;
    }

    public void setClockSkew(Duration clockSkew) {
        this.clockSkew = clockSkew;
    }

    public boolean isRequireNonce() {
        return requireNonce;
    }

    public void setRequireNonce(boolean requireNonce) {
        this.requireNonce = requireNonce;
    }

    public boolean isRequireCnfJkt() {
        return requireCnfJkt;
    }

    public void setRequireCnfJkt(boolean requireCnfJkt) {
        this.requireCnfJkt = requireCnfJkt;
    }

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public boolean isTrustForwardedHeaders() {
        return trustForwardedHeaders;
    }

    public void setTrustForwardedHeaders(boolean trustForwardedHeaders) {
        this.trustForwardedHeaders = trustForwardedHeaders;
    }

    public List<String> getTrustedProxies() {
        return trustedProxies;
    }

    public void setTrustedProxies(List<String> trustedProxies) {
        this.trustedProxies = trustedProxies != null ? trustedProxies : List.of();
    }

    public String getNonceSecret() {
        return nonceSecret;
    }

    public void setNonceSecret(String nonceSecret) {
        this.nonceSecret = nonceSecret != null ? nonceSecret : "";
    }

    public Duration getNonceTtl() {
        return nonceTtl;
    }

    public void setNonceTtl(Duration nonceTtl) {
        this.nonceTtl = nonceTtl;
    }

    public int getMaxReplayCacheSize() {
        return maxReplayCacheSize;
    }

    public void setMaxReplayCacheSize(int maxReplayCacheSize) {
        this.maxReplayCacheSize = maxReplayCacheSize;
    }

    public List<String> getProtectedPathPrefixes() {
        return protectedPathPrefixes;
    }

    public void setProtectedPathPrefixes(List<String> protectedPathPrefixes) {
        this.protectedPathPrefixes = protectedPathPrefixes;
    }

    public List<String> getExcludedPathPrefixes() {
        return excludedPathPrefixes;
    }

    public void setExcludedPathPrefixes(List<String> excludedPathPrefixes) {
        this.excludedPathPrefixes = excludedPathPrefixes;
    }

    public Set<String> getAllowedAlgorithms() {
        return allowedAlgorithms;
    }

    public void setAllowedAlgorithms(Set<String> allowedAlgorithms) {
        this.allowedAlgorithms = allowedAlgorithms;
    }
}
