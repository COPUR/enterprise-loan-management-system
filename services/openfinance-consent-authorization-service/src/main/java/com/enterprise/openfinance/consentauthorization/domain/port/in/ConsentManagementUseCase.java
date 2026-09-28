package com.enterprise.openfinance.consentauthorization.domain.port.in;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface ConsentManagementUseCase {

    Consent createConsent(CreateConsentCommand command);

    Optional<Consent> getConsent(String consentId);

    List<Consent> listConsentsByCustomer(String customerId);

    Optional<Consent> authorizeConsent(String consentId);

    Optional<Consent> revokeConsent(String consentId, String reason);

    /**
     * Whether an authorization code may be issued to the given participant's client: the consent must be
     * authorized, still active, held by that participant and cover the requested scopes.
     */
    boolean canIssueAuthorizationCode(String consentId, String participantId, Set<String> requiredScopes);
}
