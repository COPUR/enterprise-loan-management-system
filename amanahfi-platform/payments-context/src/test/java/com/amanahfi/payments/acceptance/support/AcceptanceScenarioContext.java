package com.amanahfi.payments.acceptance.support;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
public class AcceptanceScenarioContext {

    private int lastStatusCode;
    private String lastResponseBody;
    private String lastTraceparent;
    private String lastMandateId = "mandate-cbdc-v01-01";
    private String activeLfiId = "lfi-demo";
    private String lastTransferId;
    private boolean actionExecuted;
    private final Map<String, String> kycApprovedTiers = new HashMap<>();
    private final Map<String, ConsentBuilder.ConsentFixture> consents = new HashMap<>();

    public void reset() {
        lastStatusCode = 0;
        lastResponseBody = null;
        lastTraceparent = null;
        lastMandateId = "mandate-cbdc-v01-01";
        activeLfiId = "lfi-demo";
        lastTransferId = null;
        actionExecuted = false;
        kycApprovedTiers.clear();
        consents.clear();
    }

    public int getLastStatusCode() {
        return lastStatusCode;
    }

    public void setLastStatusCode(int lastStatusCode) {
        this.lastStatusCode = lastStatusCode;
    }

    public String getLastResponseBody() {
        return lastResponseBody;
    }

    public void setLastResponseBody(String lastResponseBody) {
        this.lastResponseBody = lastResponseBody;
    }

    public String getLastTraceparent() {
        return lastTraceparent;
    }

    public void setLastTraceparent(String lastTraceparent) {
        this.lastTraceparent = lastTraceparent;
    }

    public String getLastMandateId() {
        return lastMandateId;
    }

    public void setLastMandateId(String lastMandateId) {
        this.lastMandateId = lastMandateId;
    }

    public String getActiveLfiId() {
        return activeLfiId;
    }

    public void setActiveLfiId(String activeLfiId) {
        this.activeLfiId = activeLfiId;
    }

    public String getLastTransferId() {
        return lastTransferId;
    }

    public void setLastTransferId(String lastTransferId) {
        this.lastTransferId = lastTransferId;
    }

    public boolean isActionExecuted() {
        return actionExecuted;
    }

    public void markActionExecuted() {
        this.actionExecuted = true;
    }

    public void recordKycTier(String customerId, String tier) {
        kycApprovedTiers.put(customerId, tier);
    }

    public String getKycTier(String customerId) {
        return kycApprovedTiers.get(customerId);
    }

    public void recordConsent(ConsentBuilder.ConsentFixture consent) {
        consents.put(consent.consentId(), consent);
        lastMandateId = consent.consentId();
    }

    public ConsentBuilder.ConsentFixture getConsent(String consentId) {
        return consents.get(consentId);
    }
}
