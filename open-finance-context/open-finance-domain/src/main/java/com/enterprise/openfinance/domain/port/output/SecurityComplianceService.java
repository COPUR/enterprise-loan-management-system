package com.enterprise.openfinance.domain.port.output;

import com.enterprise.openfinance.domain.model.consent.Consent;
import com.enterprise.openfinance.domain.model.consent.ConsentUsageRequest;

public interface SecurityComplianceService {
    void validateCompliance(Consent consent, ConsentUsageRequest request);
    void validateInputSecurity(java.util.Map<String, Object> input);
}
