package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.consent.ConsentScope;
import com.enterprise.openfinance.domain.model.consent.ConsentPurpose;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import lombok.Builder;
import lombok.Value;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Value
@Builder
public class ConsentAuthorizationRequest {
    ConsentId consentId;
    CustomerId customerId;
    ParticipantId participantId;
    Set<ConsentScope> scopes;
    ConsentPurpose purpose;
    LocalDateTime expirationDate;
    List<String> certificates;
    String requestSignature;
    String authorizationUrl;
}
