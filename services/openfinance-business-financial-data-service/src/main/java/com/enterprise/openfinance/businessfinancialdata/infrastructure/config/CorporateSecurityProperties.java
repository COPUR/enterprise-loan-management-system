package com.enterprise.openfinance.businessfinancialdata.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "openfinance.businessfinancialdata.security")
public class CorporateSecurityProperties {

    // Must be provided via environment/runtime configuration.
    private String jwtSecret = "";
    private String issuer = "";
    private String audience = "";
    private boolean dpopRequired = true;
    private Duration dpopMaxProofAge = Duration.ofMinutes(5);
    private Duration dpopClockSkew = Duration.ofSeconds(30);
    private List<String> allowedOrigins = List.of();

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public String getIssuer() {
        return issuer;
    }

    public void setIssuer(String issuer) {
        this.issuer = issuer;
    }

    public String getAudience() {
        return audience;
    }

    public void setAudience(String audience) {
        this.audience = audience;
    }

    public boolean isDpopRequired() {
        return dpopRequired;
    }

    public void setDpopRequired(boolean dpopRequired) {
        this.dpopRequired = dpopRequired;
    }

    public Duration getDpopMaxProofAge() {
        return dpopMaxProofAge;
    }

    public void setDpopMaxProofAge(Duration dpopMaxProofAge) {
        this.dpopMaxProofAge = dpopMaxProofAge;
    }

    public Duration getDpopClockSkew() {
        return dpopClockSkew;
    }

    public void setDpopClockSkew(Duration dpopClockSkew) {
        this.dpopClockSkew = dpopClockSkew;
    }

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }
}
