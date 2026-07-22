package com.enterprise.openfinance.domain.model.participant;

import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ParticipantCertificate {
    String certificateId;
    boolean active;
}
