package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.consent.ConsentScope;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import lombok.Builder;
import lombok.Value;

import java.util.Set;

@Value
@Builder
public class DataSharingRequest {
    String requestId;
    ConsentId consentId;
    ParticipantId participantId;
    CustomerId customerId;
    Set<ConsentScope> requestedScopes;
    long dataSize;
    String dataFormat;
    String complianceRequirements;
    String encryptionMethod;
    String participantPublicKey;
    String deliveryEndpoint;
    String deliveryMethod;
    String callbackUrl;
}
