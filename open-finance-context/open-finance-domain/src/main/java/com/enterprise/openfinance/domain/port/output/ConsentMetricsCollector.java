package com.enterprise.openfinance.domain.port.output;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;

public interface ConsentMetricsCollector {
    void recordConsentUsage(ParticipantId participantId, String dataType, long dataSize);
    void recordConsentUsageFailure(com.enterprise.openfinance.domain.model.consent.ConsentId consentId, String dataType, String error);
    void recordConsentCreation(ParticipantId participantId, java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> scopes, com.enterprise.openfinance.domain.model.consent.ConsentPurpose purpose);
    void recordConsentAuthorization(ParticipantId participantId, java.util.Set<com.enterprise.openfinance.domain.model.consent.ConsentScope> scopes);
    void recordConsentRevocation(ParticipantId participantId, String reason);
    void recordConsentCleanup(int processedCount, int totalCount);
}
