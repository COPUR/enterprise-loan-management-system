package com.enterprise.openfinance.domain.port.output;

import com.enterprise.openfinance.domain.model.participant.Participant;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;

public interface ParticipantRepository {
    void save(Participant participant);
    Participant findById(ParticipantId id);
}
