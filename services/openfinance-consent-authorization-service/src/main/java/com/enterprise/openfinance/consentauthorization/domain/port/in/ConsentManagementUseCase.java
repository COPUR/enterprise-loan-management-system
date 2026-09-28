package com.enterprise.openfinance.consentauthorization.domain.port.in;

import com.enterprise.openfinance.consentauthorization.domain.command.CreateConsentCommand;
import com.enterprise.openfinance.consentauthorization.domain.model.Consent;
import com.enterprise.openfinance.consentauthorization.domain.model.ConsentRequester;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Consent lifecycle operations. Every operation is evaluated for the requester: a consent the requester may not
 * see is reported as absent ({@link Optional#empty()}), and a permitted lookup followed by a forbidden action
 * raises {@code ConsentAccessDeniedException}. Denials happen before any state change.
 */
public interface ConsentManagementUseCase {

    Consent createConsent(CreateConsentCommand command, ConsentRequester requester);

    Optional<Consent> getConsent(String consentId, ConsentRequester requester);

    List<Consent> listConsentsByCustomer(String customerId, ConsentRequester requester);

    Optional<Consent> authorizeConsent(String consentId, ConsentRequester requester);

    Optional<Consent> revokeConsent(String consentId, String reason, ConsentRequester requester);

    /**
     * Whether an authorization code may be issued, or exchanged for a token, for the given participant's client: the
     * consent must be authorized, still active, held by that participant and cover the requested scopes. It must run
     * in the caller's transaction, before the caller changes any state: the consent stays share-locked until that
     * transaction ends, so the answer cannot be invalidated by a revocation that commits in the meantime.
     */
    boolean canIssueAuthorizationCode(String consentId, String participantId, Set<String> requiredScopes);
}
