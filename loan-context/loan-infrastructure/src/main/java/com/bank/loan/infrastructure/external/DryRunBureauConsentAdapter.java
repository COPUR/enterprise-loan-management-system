package com.bank.loan.infrastructure.external;

import com.bank.loan.application.BureauConsentPort;
import com.bank.shared.kernel.domain.CustomerId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Dry-run adapter for LN-10 customer consent verification when no external consent hub is wired.
 */
@Component
public class DryRunBureauConsentAdapter implements BureauConsentPort {

    private final boolean dryRunEnabled;

    public DryRunBureauConsentAdapter(
            @Value("${lending.bureau.dry-run.enabled:true}") boolean dryRunEnabled) {
        this.dryRunEnabled = dryRunEnabled;
    }

    @Override
    public boolean hasActiveConsent(CustomerId customerId, String consentReference) {
        if (!dryRunEnabled || customerId == null || consentReference == null || consentReference.isBlank()) {
            return false;
        }
        String normalized = consentReference.trim().toUpperCase(Locale.ROOT);
        return !normalized.startsWith("REVOKED") && !normalized.startsWith("DENIED");
    }
}
