package com.enterprise.openfinance.application.saga;

import com.enterprise.openfinance.domain.model.consent.ConsentId;
import com.enterprise.openfinance.domain.model.participant.ParticipantId;

public enum DataSharingStatus {
    COMPLETED,
    FAILED,
    UNAUTHORIZED,
    FORBIDDEN,
    RATE_LIMITED,
    TIMEOUT
}
