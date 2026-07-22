package com.enterprise.openfinance.domain.port.output;

import com.enterprise.openfinance.domain.model.consent.Consent;

public interface ConsentCache {
    void put(Consent consent);
    Consent get(String id);
    void invalidate(String id);
}
