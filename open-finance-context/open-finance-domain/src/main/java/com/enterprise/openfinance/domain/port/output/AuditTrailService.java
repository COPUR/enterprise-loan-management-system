package com.enterprise.openfinance.domain.port.output;

public interface AuditTrailService {
    void logEvent(String eventType, String entityId, String details);
    void recordConsentAuthorization(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, com.enterprise.shared.domain.CustomerId customerId, String method, String ip, String userAgent);
    void recordConsentAuthorizationFailure(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, com.enterprise.shared.domain.CustomerId customerId, String reason);
    void recordConsentRevocation(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, String reason, String revokedBy, String ipAddress);
    void recordConsentRevocationFailure(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, String reason, String failureDetails);
}
