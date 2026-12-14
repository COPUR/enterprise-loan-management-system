package com.amanahfi.gateway;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Twelve-Factor route URIs for downstream services fronted by the API gateway.
 */
@ConfigurationProperties(prefix = "gateway.routes")
public class GatewayRouteProperties {

    private String onboardingUri = "";
    private String accountsUri = "";
    private String paymentsUri = "";
    private String murabahaUri = "";
    private String complianceUri = "";
    private String oauthUri = "";
    private String adminUri = "";

    public String getOnboardingUri() {
        return onboardingUri;
    }

    public void setOnboardingUri(String onboardingUri) {
        this.onboardingUri = onboardingUri;
    }

    public String getAccountsUri() {
        return accountsUri;
    }

    public void setAccountsUri(String accountsUri) {
        this.accountsUri = accountsUri;
    }

    public String getPaymentsUri() {
        return paymentsUri;
    }

    public void setPaymentsUri(String paymentsUri) {
        this.paymentsUri = paymentsUri;
    }

    public String getMurabahaUri() {
        return murabahaUri;
    }

    public void setMurabahaUri(String murabahaUri) {
        this.murabahaUri = murabahaUri;
    }

    public String getComplianceUri() {
        return complianceUri;
    }

    public void setComplianceUri(String complianceUri) {
        this.complianceUri = complianceUri;
    }

    public String getOauthUri() {
        return oauthUri;
    }

    public void setOauthUri(String oauthUri) {
        this.oauthUri = oauthUri;
    }

    public String getAdminUri() {
        return adminUri;
    }

    public void setAdminUri(String adminUri) {
        this.adminUri = adminUri;
    }
}
