package com.enterprise.openfinance.domain.port.output;

import com.enterprise.openfinance.domain.model.consent.Consent;
import com.enterprise.openfinance.domain.model.consent.ConsentId;

import com.enterprise.openfinance.domain.model.participant.ParticipantId;
import com.enterprise.shared.domain.CustomerId;
import java.util.List;
import java.util.Optional;

public interface ConsentRepository {
    void save(Consent consent);
    Consent findById(ConsentId id);
    List<Consent> findActiveConsentsByCustomer(CustomerId customerId, Optional<ParticipantId> participantId);
    List<Consent> findExpiredConsents();
}
